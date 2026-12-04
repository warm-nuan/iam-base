package com.iambase.modules.captcha;

import javax.imageio.ImageIO;
import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Area;
import java.awt.geom.Ellipse2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * 滑块拼图图片渲染：背景切两个缺口——一个是拼块的真实形状，另一个是镜像形状的干扰项。
 * 拼块只发给真实缺口的那块；人眼按形状一眼可辨，机器做轮廓检测则有两个候选、易混淆。
 * 服务端只保留真实缺口的 targetX 作为答案。
 */
final class SlideCaptchaImages {

    static final int WIDTH = 310;
    static final int HEIGHT = 155;
    static final int PIECE = 40;
    static final int BUMP = 5;
    static final int PIECE_BOX = PIECE + BUMP * 2;

    private static final int TX_MIN = 50;
    private static final int TX_MAX = WIDTH - PIECE_BOX - 20;
    private static final int TY_MIN = 6;
    private static final int TY_MAX = HEIGHT - PIECE_BOX - 6;
    /** 真缺口与干扰缺口 x 距离下限：两个候选都要真正「二选一」 */
    static final int MIN_TX_GAP = 70;

    record Images(int targetX, int targetY, int decoyX, int decoyY,
                  String background, String slider) {}

    private SlideCaptchaImages() {}

    static Images render(SecureRandom rnd) {
        int tx1 = TX_MIN + rnd.nextInt(TX_MAX - TX_MIN + 1);
        int tx2 = tx1;
        for (int i = 0; Math.abs(tx2 - tx1) < MIN_TX_GAP && i < 64; i++) {
            tx2 = TX_MIN + rnd.nextInt(TX_MAX - TX_MIN + 1);
        }
        int ty1 = TY_MIN + rnd.nextInt(TY_MAX - TY_MIN + 1);
        int ty2 = TY_MIN + rnd.nextInt(TY_MAX - TY_MIN + 1);

        java.awt.Shape real = pieceShape();
        java.awt.Shape decoy = decoyShape();
        BufferedImage texture = texture(rnd);

        // 背景：纹理 + 真缺口（拼块形状）+ 干扰缺口（镜像形状）
        BufferedImage bg = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = bg.createGraphics();
        g.drawImage(texture, 0, 0, null);
        cutNotch(g, real, tx1, ty1);
        cutNotch(g, decoy, tx2, ty2);
        g.dispose();

        // 拼块：只按真实缺口位置取样
        BufferedImage slider = sample(texture, real, tx1, ty1);

        return new Images(tx1, ty1, tx2, ty2, toDataUri(bg), toDataUri(slider));
    }

    private static void cutNotch(Graphics2D g, java.awt.Shape shape, int tx, int ty) {
        g.translate(tx, ty);
        g.setColor(new Color(0, 0, 0, 140));
        g.fill(shape);
        g.setColor(new Color(255, 255, 255, 190));
        g.setStroke(new BasicStroke(2f));
        g.draw(shape);
        g.translate(-tx, -ty);
    }

    private static BufferedImage sample(BufferedImage texture, java.awt.Shape shape, int tx, int ty) {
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
        return slider;
    }

    /** 真实拼块形状：圆角方块 + 顶部/右侧两个半圆凸起 */
    private static java.awt.Shape pieceShape() {
        double d = BUMP * 2.0;
        Area shape = new Area(new RoundRectangle2D.Double(BUMP, BUMP, PIECE, PIECE, 12, 12));
        shape.add(new Area(new Ellipse2D.Double(PIECE / 2.0, 0, d, d)));
        shape.add(new Area(new Ellipse2D.Double(PIECE, PIECE / 2.0, d, d)));
        return shape;
    }

    /** 干扰缺口形状：真实形状的 180° 镜像（凸起在底部/左侧），尺寸轮廓相近但形状不符 */
    private static java.awt.Shape decoyShape() {
        double d = BUMP * 2.0;
        Area shape = new Area(new RoundRectangle2D.Double(BUMP, BUMP, PIECE, PIECE, 12, 12));
        shape.add(new Area(new Ellipse2D.Double(PIECE / 2.0, PIECE, d, d)));
        shape.add(new Area(new Ellipse2D.Double(0, PIECE / 2.0, d, d)));
        return shape;
    }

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
