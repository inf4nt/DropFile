package com.evolution.dropfiletui.component;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.LuminanceSource;
import com.google.zxing.NotFoundException;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.ChecksumException;
import com.google.zxing.FormatException;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

class QrCodeTest {

    private static final int SCALE = 4;

    private String decode(QrCode code) throws NotFoundException, ChecksumException, FormatException {
        int width = code.columns() * SCALE;
        int height = code.lines() * 2 * SCALE;
        int[] pixels = new int[width * height];
        Arrays.fill(pixels, 0xFFFFFF);
        for (int line = 0; line < code.lines(); line++) {
            for (int column = 0; column < code.columns(); column++) {
                char block = code.line(line).charAt(column);
                paint(pixels, width, column, 2 * line, block == '█' || block == '▀');
                paint(pixels, width, column, 2 * line + 1, block == '█' || block == '▄');
            }
        }
        LuminanceSource source = new RGBLuminanceSource(width, height, pixels);
        return new QRCodeReader().decode(new BinaryBitmap(new HybridBinarizer(source))).getText();
    }

    private void paint(int[] pixels, int width, int column, int row, boolean black) {
        for (int y = row * SCALE; black && y < (row + 1) * SCALE; y++) {
            Arrays.fill(pixels, y * width + column * SCALE, y * width + (column + 1) * SCALE, 0);
        }
    }

    @Test
    void theDrawnCodeHoldsTheText() throws Exception {
        String link = "http://192.0.2.10:18181/s/qs/fakeid000001";
        QrCode code = new QrCode(link);

        assertThat(code.columns()).isEqualTo(31);
        assertThat(code.lines()).isEqualTo(16);
        assertThat(decode(code)).isEqualTo(link);
    }
}
