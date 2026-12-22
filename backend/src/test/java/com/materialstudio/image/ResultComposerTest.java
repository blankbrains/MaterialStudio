package com.materialstudio.image;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ImageIO 合成逻辑的纯 JDK 校验（与 GenerateStage 中的绘制方式一致）：
 * 不能依赖真实素材，这里验证「合法图片可解码 + 损坏字节可降级」的边界。
 */
class ResultComposerTest {

    private static byte[] png(int w, int h, Color color) throws Exception {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(color);
        g.fillRect(0, 0, w, h);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return out.toByteArray();
    }

    @Test
    @DisplayName("合法 PNG 可被 ImageIO 解码且尺寸正确")
    void decodesValidPng() throws Exception {
        BufferedImage img = ImageIO.read(new ByteArrayInputStream(png(320, 240, new Color(120, 40, 40))));
        assertNotNull(img);
        assertEquals(320, img.getWidth());
        assertEquals(240, img.getHeight());
        assertEquals(new Color(120, 40, 40).getRGB(), img.getRGB(10, 10));
    }

    @Test
    @DisplayName("损坏字节 ImageIO.read 返回 null（GenerateStage 据此走占位图降级）")
    void corruptBytesReturnNull() throws Exception {
        BufferedImage img = ImageIO.read(new ByteArrayInputStream("not-an-image".getBytes()));
        assertEquals(null, img);
    }

    @Test
    @DisplayName("JPEG 编码结果可读且体积非空")
    void writesJpeg() throws Exception {
        BufferedImage img = new BufferedImage(100, 100, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertTrue(ImageIO.write(img, "jpg", out));
        assertTrue(out.size() > 50);
    }
}
