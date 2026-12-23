/*
 * PlugPort - a small serial port library for Java, with plug and unplug detection.
 * Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
 * Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
 */
package tester;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;

/** The app icon, a plug, drawn at any size. */
final class AppIcon {
    private AppIcon() { }

    static BufferedImage draw(int size) {
        BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.scale(size / 64.0, size / 64.0);
        g.setColor(new Color(0x0F766E));
        g.fill(new RoundRectangle2D.Double(2, 2, 60, 60, 16, 16));
        g.setColor(Color.WHITE);
        g.fill(new RoundRectangle2D.Double(22, 11, 5, 16, 3, 3));     // pins
        g.fill(new RoundRectangle2D.Double(37, 11, 5, 16, 3, 3));
        Path2D body = new Path2D.Double();
        body.moveTo(16, 25);
        body.lineTo(48, 25);
        body.lineTo(48, 31);
        body.curveTo(48, 41, 41, 45, 32, 45);
        body.curveTo(23, 45, 16, 41, 16, 31);
        body.closePath();
        g.fill(body);
        g.setStroke(new BasicStroke(5, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(new java.awt.geom.Line2D.Double(32, 44, 32, 53));      // cable
        g.dispose();
        return img;
    }
}
