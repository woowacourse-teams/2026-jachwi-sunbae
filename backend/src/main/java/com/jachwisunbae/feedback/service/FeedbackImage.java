package com.jachwisunbae.feedback.service;

import static com.jachwisunbae.common.exception.errorcode.ErrorCode.FEEDBACK_SUBMISSION_FAILED;

import com.jachwisunbae.common.exception.server.InternalSystemException;
import com.jachwisunbae.feedback.domain.FeedbackAttachment;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.awt.image.IndexColorModel;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.BufferOverflowException;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageOutputStream;

record FeedbackImage(FeedbackAttachment attachment, byte[] bytes) {

    private static final double RESIZE_RATIO = 0.8;

    static FeedbackImage sanitize(final byte[] bytes, final int index, final String key) {
        DecodedScreenshot decoded = DecodedScreenshot.decode(bytes, index);
        String format = decoded.format().equals("jpeg") ? "jpeg" : "png";
        BufferedImage original = decoded.pixels();
        BufferedImage pixels = original;
        // 색상표 PNG는 RGB로 펼치면 같은 해상도에서도 용량이 크게 늘어난다.
        if (!(original.getColorModel() instanceof IndexColorModel)) {
            pixels = render(original, original.getWidth(), original.getHeight());
        }
        while (true) {
            try {
                byte[] encoded = encode(pixels, format);
                var attachment = new FeedbackAttachment("image/" + format, encoded.length, key);
                return new FeedbackImage(attachment, encoded);
            } catch (BufferOverflowException tooLarge) {
                if (pixels.getWidth() == 1 && pixels.getHeight() == 1) {
                    throw new InternalSystemException(FEEDBACK_SUBMISSION_FAILED, "스크린샷을 축소할 수 없습니다.");
                }
                // 원본에서 다시 그려 반복 축소에 따른 화질 손실을 줄인다.
                int width = Math.max(1, (int) (pixels.getWidth() * RESIZE_RATIO));
                int height = Math.max(1, (int) (pixels.getHeight() * RESIZE_RATIO));
                pixels = render(original, width, height);
            }
        }
    }

    private static BufferedImage render(final BufferedImage source, final int width, final int height) {
        int type = source.getColorModel().hasAlpha() ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB;
        var pixels = new BufferedImage(width, height, type);
        var graphics = pixels.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            graphics.drawImage(source, 0, 0, width, height, null);
        } finally {
            graphics.dispose();
        }
        return pixels;
    }

    private static byte[] encode(final BufferedImage pixels, final String format) {
        // 원본 메타데이터를 전달하지 않고 픽셀만 다시 저장한다.
        var buffer = new ByteArrayOutputStream();
        try (var output = new LimitedImageOutput(buffer)) {
            if (!ImageIO.write(pixels, format, output)) {
                throw new InternalSystemException(FEEDBACK_SUBMISSION_FAILED, "스크린샷 인코딩에 실패했습니다.");
            }
        } catch (IOException exception) {
            throw new InternalSystemException(FEEDBACK_SUBMISSION_FAILED, "스크린샷 인코딩에 실패했습니다.", exception);
        }
        return buffer.toByteArray();
    }

    private static final class LimitedImageOutput extends MemoryCacheImageOutputStream {

        private LimitedImageOutput(final ByteArrayOutputStream buffer) {
            super(buffer);
        }

        @Override
        public void write(final int value) throws IOException {
            checkSize(1);
            super.write(value);
        }

        @Override
        public void write(final byte[] data, final int offset, final int length) throws IOException {
            checkSize(length);
            super.write(data, offset, length);
        }

        private void checkSize(final int length) throws IOException {
            if (getStreamPosition() + length > FeedbackAttachment.MAX_BYTES) {
                throw new BufferOverflowException();
            }
        }
    }
}
