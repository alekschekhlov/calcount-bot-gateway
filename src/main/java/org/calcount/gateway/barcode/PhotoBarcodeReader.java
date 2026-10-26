package org.calcount.gateway.barcode;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.NotFoundException;
import com.google.zxing.client.j2se.BufferedImageLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * Reads a product barcode from a photo with ZXing, in the gateway: Claude vision is slower, costs tokens
 * and can misread a digit. Only product formats count; a QR code on a package is not a product barcode.
 */
@Component
public class PhotoBarcodeReader {

    private static final Map<DecodeHintType, Object> HINTS = new EnumMap<>(DecodeHintType.class);

    static {
        HINTS.put(DecodeHintType.POSSIBLE_FORMATS,
                List.of(BarcodeFormat.EAN_13, BarcodeFormat.EAN_8, BarcodeFormat.UPC_A));
        HINTS.put(DecodeHintType.TRY_HARDER, Boolean.TRUE);
    }

    /**
     * Decodes EAN-13, EAN-8 or UPC-A from an image, trying hard (slower, more tolerant of blur and angle).
     * The decoded text must also pass {@link BarcodeDetector#isValid}.
     *
     * @param image the encoded image bytes (JPEG, PNG...), may be null or empty
     * @return the barcode digits, or empty when the photo has none, is not an image, or fails validation
     */
    public Optional<String> read(byte[] image) {
        if (image == null || image.length == 0) {
            return Optional.empty();
        }
        try {
            var bufferedImage = javax.imageio.ImageIO.read(new ByteArrayInputStream(image));
            if (bufferedImage == null) {
                return Optional.empty();
            }
            var bitmap = new BinaryBitmap(new HybridBinarizer(new BufferedImageLuminanceSource(bufferedImage)));
            String text = new MultiFormatReader().decode(bitmap, HINTS).getText();
            return BarcodeDetector.isValid(text) ? Optional.of(text) : Optional.empty();
        } catch (NotFoundException | IOException e) {
            return Optional.empty();
        }
    }
}
