package com.jachwisunbae.feedback.service;

import static com.jachwisunbae.common.exception.errorcode.ErrorCode.FEEDBACK_INVALID_ATTACHMENT;

import com.jachwisunbae.common.exception.client.InvalidInputException;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.CRC32;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;

record DecodedScreenshot(BufferedImage pixels, String format) {

    private static final long MAX_PIXELS = 20_000_000;

    static DecodedScreenshot decode(final byte[] bytes, final int index) {
        try (var stream = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            var readers = ImageIO.getImageReaders(stream);
            if (!readers.hasNext()) {
                throw invalid(index);
            }
            var reader = readers.next();
            try {
                reader.setInput(stream, false, true);
                String format = reader.getFormatName().toLowerCase(Locale.ROOT);
                if (!validContainer(bytes, format)) {
                    throw invalid(index);
                }
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width <= 0 || height <= 0 || (long) width * height > MAX_PIXELS) {
                    throw invalid(index);
                }
                AtomicBoolean warning = new AtomicBoolean();
                reader.addIIOReadWarningListener((source, message) -> warning.set(true));
                BufferedImage image = reader.read(0);
                if (image == null || warning.get()) {
                    throw invalid(index);
                }
                return new DecodedScreenshot(image, format);
            } finally {
                reader.dispose();
            }
        } catch (IOException | IllegalArgumentException | IndexOutOfBoundsException exception) {
            throw invalid(index);
        }
    }

    private static boolean validContainer(final byte[] bytes, final String format) {
        return switch (format) {
            case "jpeg" -> bytes.length >= 4 && bytes[bytes.length - 2] == (byte) 0xff
                    && bytes[bytes.length - 1] == (byte) 0xd9;
            case "png" -> validStaticPng(bytes);
            case "webp" -> validStaticWebp(bytes);
            default -> false;
        };
    }

    // 일부 reader는 첫 프레임만 반환한다. 컨테이너의 애니메이션 표시를 읽어 정적 파일만 허용한다.
    private static boolean validStaticPng(final byte[] bytes) {
        int offset = 8;
        while (offset <= bytes.length - 12) {
            long length = uint32(bytes, offset, true);
            int type = offset + 4;
            long next = offset + length + 12;
            if (next > bytes.length || !validPngChecksum(bytes, type, (int) length)) {
                return false;
            }
            if (chunk(bytes, type, "IEND")) {
                return length == 0 && next == bytes.length;
            }
            if (chunk(bytes, type, "acTL") || chunk(bytes, type, "fcTL") || chunk(bytes, type, "fdAT")) {
                return false;
            }
            offset = (int) next;
        }
        return false;
    }

    private static boolean validStaticWebp(final byte[] bytes) {
        if (bytes.length < 12 || uint32(bytes, 4, false) + 8 != bytes.length) {
            return false;
        }
        int offset = 12;
        while (offset <= bytes.length - 8) {
            long length = uint32(bytes, offset + 4, false);
            long next = offset + length + 8 + length % 2;
            if (next > bytes.length || isAnimatedWebpChunk(bytes, offset, length)) {
                return false;
            }
            offset = (int) next;
        }
        return offset == bytes.length;
    }

    private static boolean isAnimatedWebpChunk(final byte[] bytes, final int offset, final long length) {
        return chunk(bytes, offset, "ANIM") || chunk(bytes, offset, "ANMF")
                || (chunk(bytes, offset, "VP8X") && length > 0 && (bytes[offset + 8] & 2) != 0);
    }

    private static long uint32(final byte[] bytes, final int offset, final boolean bigEndian) {
        long result = 0;
        for (int i = 0; i < 4; i++) {
            result = (result << 8) | (bytes[offset + (bigEndian ? i : 3 - i)] & 255L);
        }
        return result;
    }

    private static boolean chunk(final byte[] bytes, final int offset, final String name) {
        for (int i = 0; i < 4; i++) {
            if (bytes[offset + i] != name.charAt(i)) {
                return false;
            }
        }
        return true;
    }

    private static InvalidInputException invalid(final int index) {
        return InvalidInputException.forField(FEEDBACK_INVALID_ATTACHMENT, "screenshots[" + index + "]");
    }

    private static boolean validPngChecksum(final byte[] bytes, final int offset, final int length) {
        CRC32 checksum = new CRC32();
        checksum.update(bytes, offset, length + 4);
        return checksum.getValue() == uint32(bytes, offset + length + 4, true);
    }
}
