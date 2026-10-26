# calcount-bot-gateway

The only service that talks to Telegram. It receives updates, answers commands at once through
food-service, publishes everything else to Kafka, and turns the worker's results into replies. It keeps no
state, so it scales horizontally. Spec: `../spec.md` (bot-gateway, Barcode flow, Idempotency); messages:
`../messages.md`, library `../messages-schema`.

## What it does

| Update | Handling |
| --- | --- |
| Command (`/start /help /tz /lang /country /today /stats /usage /del /undo /edit`) | Answered at once through food-service. `/undo` and `/edit` use the message as `Idempotency-Key` |
| Text naming a food | `kind: text` → worker → Claude → logged at once |
| Photo | The largest size is downloaded and scanned with ZXing. A barcode → `kind: barcode`; otherwise `kind: photo` (Claude) |
| Text with a barcode | `kind: barcode`, `text` = the rest (`150 g`, `one cup`). Alone: the product is offered; with a quantity: logged at once |
| Button `bp:` / `bw:` / `bo:` / `ba:` | The barcode flow: pick a product, pick a weight, type another weight, or "not this product" |
| Reply to the weight prompt (`Product #77`) | `kind: log_food` with the typed weight |
| `meals.results.v1` | Rendered in the user's language and sent once (food-service remembers sent replies) |

A number is a barcode only if its length is an EAN-8/UPC-A/EAN-13/GTIN-14 length and its GS1 check digit is right,
so phone numbers and dates in a food message are not mistaken for one. A package photo whose barcode ZXing cannot
read is simply a food photo.

`request_id = UUIDv5("{provider}:{chat_id}:{message_id}")` (from `messages-schema`), so a redelivered update gives the
same request and no duplicate effect. If Kafka does not acknowledge, the webhook answers `500` and Telegram
delivers the update again. For a button tap or a typed weight the id comes from the message acted on (a double tap
logs one entry).

## Not built yet

Recipes (`/recipe*`), label photos (`/override`, the "Not this product" button, label replies), `/admin_resolve`,
`/share_off`: they answer "not available yet". The label photo handling exists behind
`gateway.label-photos-enabled` (default `false`) and needs food-service and the worker to support it.

## Configuration

| Variable | Source | Meaning |
| --- | --- | --- |
| `TELEGRAM_BOT_TOKEN` | Secret | Bot API |
| `TELEGRAM_WEBHOOK_SECRET` | Secret | `secret_token` of `setWebhook`; a mismatch is `403`, an empty secret refuses everything |
| `TELEGRAM_WEBHOOK_URL` | ConfigMap | Registered with `setWebhook` at start (skipped when empty) |
| `SPRING_KAFKA_BOOTSTRAP_SERVERS` | ConfigMap | Kafka |
| `FOOD_SERVICE_URL` | ConfigMap | food-service base URL |

Profile `local`: no webhook, long polling (`getUpdates`) with a single replica, for a cluster with no public HTTPS address.

## Build

`./gradlew build` needs Java 25 and Docker (a real Kafka via Testcontainers; WireMock plays Telegram and
food-service: no real network). While `messages-schema` is unpublished the build uses the sibling folder.

Image: `docker build --build-context messages-schema=../messages-schema -t calcount-bot-gateway:dev .`
