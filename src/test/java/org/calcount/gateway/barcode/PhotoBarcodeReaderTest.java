package org.calcount.gateway.barcode;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.MultiFormatWriter;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import com.google.zxing.common.BitMatrix;
import java.io.ByteArrayOutputStream;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

class PhotoBarcodeReaderTest {

    private final PhotoBarcodeReader reader = new PhotoBarcodeReader();

    private static byte[] png(BarcodeFormat format, String contents, int width, int height) throws Exception {
        BitMatrix matrix = new MultiFormatWriter().encode(contents, format, width, height);
        var out = new ByteArrayOutputStream();
        MatrixToImageWriter.writeToStream(matrix, "PNG", out);
        return out.toByteArray();
    }

    @Test
    void readsAnEan13() throws Exception {
        assertThat(reader.read(png(BarcodeFormat.EAN_13, "8410000000009", 400, 160))).contains("8410000000009");
    }

    @Test
    void readsAnEan8AndAUpcA() throws Exception {
        assertThat(reader.read(png(BarcodeFormat.EAN_8, "96385074", 300, 120))).contains("96385074");
        assertThat(reader.read(png(BarcodeFormat.UPC_A, "012345678905", 400, 160))).contains("012345678905");
    }

    @Test
    void aPhotoWithoutABarcodeGivesNothing() throws Exception {
        var blank = new BufferedImage(300, 200, BufferedImage.TYPE_INT_RGB);
        var out = new ByteArrayOutputStream();
        ImageIO.write(blank, "PNG", out);

        assertThat(reader.read(out.toByteArray())).isEmpty();
    }

    @Test
    void aQrCodeIsNotAProductBarcode() throws Exception {
        assertThat(reader.read(png(BarcodeFormat.QR_CODE, "https://example.com", 300, 300))).isEmpty();
    }

    @Test
    void somethingThatIsNotAnImageGivesNothing() {
        assertThat(reader.read("not an image".getBytes())).isEmpty();
        assertThat(reader.read(new byte[0])).isEmpty();
        assertThat(reader.read(null)).isEmpty();
    }
}
