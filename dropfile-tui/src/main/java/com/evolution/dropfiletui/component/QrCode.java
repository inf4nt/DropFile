package com.evolution.dropfiletui.component;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** A QR code as lines of half blocks: two rows of modules in one line. Drawn black on white. */
public class QrCode {

    private final List<String> lines = new ArrayList<>();

    private final int columns;

    public QrCode(String text) {
        BitMatrix matrix = encode(text);
        this.columns = matrix.getWidth();
        for (int y = 0; y < matrix.getHeight(); y += 2) {
            StringBuilder line = new StringBuilder();
            for (int x = 0; x < matrix.getWidth(); x++) {
                boolean top = matrix.get(x, y);
                boolean bottom = y + 1 < matrix.getHeight() && matrix.get(x, y + 1);
                line.append(top && bottom ? '█' : top ? '▀' : bottom ? '▄' : ' ');
            }
            lines.add(line.toString());
        }
    }

    private BitMatrix encode(String text) {
        try {
            // the character set is set only where it is needed: naming it makes the code one size larger
            boolean ascii = StandardCharsets.US_ASCII.newEncoder().canEncode(text);
            Map<EncodeHintType, Object> hints = ascii
                    ? Map.of(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.L, EncodeHintType.MARGIN, 1)
                    : Map.of(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.L, EncodeHintType.MARGIN, 1,
                    EncodeHintType.CHARACTER_SET, StandardCharsets.UTF_8.name());
            return new QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, hints);
        } catch (WriterException e) {
            throw new IllegalStateException("Failed to generate QR code", e);
        }
    }

    public int columns() {
        return columns;
    }

    public int lines() {
        return lines.size();
    }

    public String line(int index) {
        return lines.get(index);
    }
}
