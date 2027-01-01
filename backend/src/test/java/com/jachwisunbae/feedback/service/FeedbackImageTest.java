package com.jachwisunbae.feedback.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jachwisunbae.common.exception.client.InvalidInputException;
import com.jachwisunbae.feedback.domain.FeedbackAttachment;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;
import java.awt.image.IndexColorModel;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Base64;
import java.util.Random;
import java.util.zip.CRC32;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class FeedbackImageTest {

    @Test
    @DisplayName("RGB로 펼치면 5MiB를 넘는 색상표 PNG는 원본 해상도와 색을 보존한다")
    void preservesIndexedPng() throws IOException {
        var random = new Random(84);
        byte[] palette = new byte[768];
        random.nextBytes(palette);
        var image = new BufferedImage(2048, 2048, BufferedImage.TYPE_BYTE_INDEXED,
                new IndexColorModel(8, 256, palette, 0, false));
        random.nextBytes(((DataBufferByte) image.getRaster().getDataBuffer()).getData());

        BufferedImage saved = sanitizePng(image);

        assertThat(saved.getWidth()).isEqualTo(2048);
        assertThat(saved.getHeight()).isEqualTo(2048);
        assertThat(saved.getRGB(123, 456)).isEqualTo(image.getRGB(123, 456));
    }

    @Test
    @DisplayName("변환한 PNG가 저장 한도를 넘으면 비율을 유지해 축소한다")
    void scalesOnlyWhenEncodedImageExceedsLimit() throws IOException {
        var image = new BufferedImage(2560, 1920, BufferedImage.TYPE_BYTE_GRAY);
        new Random(42).nextBytes(((DataBufferByte) image.getRaster().getDataBuffer()).getData());

        BufferedImage saved = sanitizePng(image);

        assertThat(saved.getWidth()).isLessThan(image.getWidth());
        assertThat(saved.getWidth() * 3).isEqualTo(saved.getHeight() * 4);
    }

    @Test
    @DisplayName("JPEG와 정적 WebP는 각각 JPEG와 PNG로 재인코딩한다")
    void reencodesJpegAndWebp() throws IOException {
        byte[] jpeg = encode(new BufferedImage(20, 10, BufferedImage.TYPE_INT_RGB), "jpeg");
        byte[] webp = Base64.getDecoder().decode("UklGRhoAAABXRUJQVlA4TA0AAAAvAAAAEAcQERGIiP4HAA==");

        var photo = FeedbackImage.sanitize(jpeg, 0, "photo");
        var screenshot = FeedbackImage.sanitize(webp, 1, "screenshot");

        assertThat(photo.attachment().mediaType()).isEqualTo("image/jpeg");
        assertThat(ImageIO.read(new ByteArrayInputStream(photo.bytes())).getWidth()).isEqualTo(20);
        assertThat(screenshot.attachment().mediaType()).isEqualTo("image/png");
        assertThat(ImageIO.read(new ByteArrayInputStream(screenshot.bytes())).getWidth()).isOne();
    }

    @Test
    @DisplayName("애니메이션 표시가 있는 PNG를 거절하고 해당 파일의 순번을 반환한다")
    void rejectsAnimatedPng() throws IOException {
        byte[] png = encode(new BufferedImage(2, 2, BufferedImage.TYPE_INT_ARGB), "png");
        var animated = ByteBuffer.allocate(png.length + 20);
        animated.put(png, 0, 33).putInt(8).putInt(0x6163544C).putInt(2).putInt(0);
        var crc = new CRC32();
        crc.update(animated.array(), 37, 12);
        animated.putInt((int) crc.getValue()).put(png, 33, png.length - 33);

        assertThatThrownBy(() -> FeedbackImage.sanitize(animated.array(), 1, "invalid"))
                .isInstanceOfSatisfying(InvalidInputException.class,
                        error -> assertThat(error.getField()).isEqualTo("screenshots[1]"));
    }

    private BufferedImage sanitizePng(BufferedImage image) throws IOException {
        byte[] source = encode(image, "png");
        assertThat(source.length).isLessThanOrEqualTo(FeedbackAttachment.MAX_BYTES);
        var stored = FeedbackImage.sanitize(source, 0, "image");
        assertThat(stored.bytes().length).isBetween(1, FeedbackAttachment.MAX_BYTES);
        assertThat(stored.attachment().size()).isEqualTo(stored.bytes().length);
        return ImageIO.read(new ByteArrayInputStream(stored.bytes()));
    }

    private byte[] encode(BufferedImage image, String format) throws IOException {
        var bytes = new ByteArrayOutputStream();
        ImageIO.write(image, format, bytes);
        return bytes.toByteArray();
    }
}
