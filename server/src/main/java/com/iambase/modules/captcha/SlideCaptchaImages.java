package com.iambase.modules.captcha;

import javax.imageio.ImageIO;
import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.Area;
import java.awt.geom.Ellipse2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * 滑块拼图验证码图片渲染（纯 AWT 生成，无需素材文件）。
 * 画布 310x155；拼图块 55px + 7px 凸起边距，滑块图实际 69x69。
 * 服务端只保留 targetX 作为答案，前端仅拿到背景图（带缺口）、滑块图与 y 坐标。
 */
final class SlideCaptchaImages {

    static final int WIDTH = 310;
    static final int HEIGHT = 155;
    static final int PIECE = 55;
    static final int BUMP = 7;
    static final int PIECE_BOX = PIECE + BUMP * 2;

    /** 缺口位置范围：左侧留出拖动行程，四周留边 */
    private static final int TX_MIN = 50;
    private static final int TX_MAX = WIDTH - PIECE_BOX - 20;
    private static final int TY_MIN = 6;
    private static final int TY_MAX = HEIGHT - PIECE_BOX - 6;

    private SlideCaptchaImages() {}

    record Images(int targetX, int targetY, String background, String slider) {}

    static Images render(SecureRandom rnd) {
        int tx = TX_MIN + rnd.nextInt(TX_MAX - TX_MIN + 1);
        int ty = TY_MIN + rnd.nextInt(TY_MAX - TY_MIN + 1);
        Shape shape = pieceShape();
        BufferedImage texture = texture(rnd);

        // 背景：纹理 + 缺口（半透明深色内凹 + 高亮描边）
        BufferedImage bg = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = bg.createGraphics();
        g.drawImage(texture, 0, 0, null);
        g.translate(tx, ty);
        g.setColor(new Color(0, 0, 0, 140));
        g.fill(shape);
        g.setColor(new Color(255, 255, 255, 190));
        g.setStroke(new BasicStroke(2f));
        g.draw(shape);
        g.dispose();

        // 滑块：从原始纹理取样，按拼图形状做 alpha 蒙版 + 描边
        BufferedImage slider = new BufferedImage(PIECE_BOX, PIECE_BOX, BufferedImage.TYPE_INT_ARGB);
        Graphics2D s = slider.createGraphics();
        s.drawImage(texture.getSubimage(tx, ty, PIECE_BOX, PIECE_BOX), 0, 0, null);
        s.setComposite(AlphaComposite.DstIn);
        s.setColor(Color.BLACK);
        s.fill(shape);
        s.setComposite(AlphaComposite.SrcOver);
        s.setColor(new Color(255, 255, 255, 210));
        s.setStroke(new BasicStroke(2f));
        s.draw(shape);
        s.dispose();

        return new Images(tx, ty, toDataUri(bg), toDataUri(slider));
    }

    /** 拼图块形状：圆角方块 + 顶部/右侧两个半圆凸起，整体落在 PIECE_BOX 内 */
    private static Shape pieceShape() {
        double d = BUMP * 2.0;
        Area shape = new Area(new RoundRectangle2D.Double(BUMP, BUMP, PIECE, PIECE, 12, 12));
        shape.add(new Area(new Ellipse2D.Double(PIECE / 2.0, 0, d, d)));
        shape.add(new Area(new Ellipse2D.Double(PIECE, PIECE / 2.0, d, d)));
        return shape;
    }

    /** 随机渐变 + 色块/线条纹理 */
    private static BufferedImage texture(SecureRandom rnd) {
        BufferedImage img = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        float hue = rnd.nextFloat();
        g.setPaint(new java.awt.GradientPaint(0, 0, hsb(hue, 0.5f, 0.9f),
                WIDTH, HEIGHT, hsb(hue + 0.12f, 0.55f, 0.6f)));
        g.fillRect(0, 0, WIDTH, HEIGHT);
        for (int i = 0; i < 18; i++) {
            g.setColor(hsb(rnd.nextFloat(), 0.45f, 0.55f + rnd.nextFloat() * 0.4f,
                    60 + rnd.nextInt(70)));
            int w = 24 + rnd.nextInt(70);
            int h = 16 + rnd.nextInt(50);
            int x = rnd.nextInt(WIDTH);
            int y = rnd.nextInt(HEIGHT);
            switch (rnd.nextInt(4)) {
                case 0 -> g.fillOval(x, y, w, h);
                case 1 -> g.fillArc(x - w / 2, y - h / 2, w * 2, h * 2,
                        rnd.nextInt(360), 60 + rnd.nextInt(120));
                case 2 -> g.fillRoundRect(x, y, w, h, 10, 10);
                default -> g.fillRect(x, y, w, h);
            }
        }
        g.setStroke(new BasicStroke(1.5f));
        for (int i = 0; i < 5; i++) {
            g.setColor(hsb(rnd.nextFloat(), 0.3f, 1f, 90));
            g.drawLine(rnd.nextInt(WIDTH), rnd.nextInt(HEIGHT),
                    rnd.nextInt(WIDTH), rnd.nextInt(HEIGHT));
        }
        g.dispose();
        return img;
    }

    private static Color hsb(float h, float s, float b) {
        return new Color(Color.HSBtoRGB(normalize(h), s, b));
    }

    private static Color hsb(float h, float s, float b, int alpha) {
        int rgb = Color.HSBtoRGB(normalize(h), s, b) & 0xFFFFFF;
        return new Color((alpha << 24) | rgb, true);
    }

    private static float normalize(float h) {
        return ((h % 1f) + 1f) % 1f;
    }

    private static String toDataUri(BufferedImage img) {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            ImageIO.write(img, "png", out);
            return "data:image/png;base64," + Base64.getEncoder().encodeToString(out.toByteArray());
        } catch (IOException e) {
            throw new IllegalStateException("验证码图片生成失败", e);
        }
    }
}
