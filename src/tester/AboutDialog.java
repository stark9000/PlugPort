/*
 * PlugPort - a small serial port library for Java, with plug and unplug detection.
 * Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
 * Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
 */
package tester;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Desktop;
import java.awt.Font;
import java.awt.Window;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.net.URI;
import javax.swing.*;
import stark.plugport.PlugPort;

/** Shows the version, the sponsor and the licence. Please keep the sponsor line. */
final class AboutDialog {
    private AboutDialog() { }

    static void show(Window owner) {
        JDialog d = new JDialog(owner, "About " + PlugPort.NAME, JDialog.ModalityType.APPLICATION_MODAL);
        JPanel text = new JPanel();
        text.setLayout(new BoxLayout(text, BoxLayout.Y_AXIS));
        text.setBorder(BorderFactory.createEmptyBorder(20, 28, 12, 28));

        add(text, new JLabel(new ImageIcon(AppIcon.draw(64))), 8);
        add(text, label(PlugPort.NAME, Font.BOLD, 22), 2);
        add(text, label("Version " + PlugPort.VERSION, Font.PLAIN, 12), 14);
        add(text, label("Sponsored by " + PlugPort.SPONSOR, Font.BOLD, 17), 2);
        add(text, link(), 14);
        add(text, label(PlugPort.COPYRIGHT, Font.PLAIN, 12), 2);
        add(text, label("Licensed under the Apache License, Version 2.0", Font.PLAIN, 12), 2);
        add(text, label("See the LICENSE and NOTICE files; copies must keep the sponsor line", Font.PLAIN, 12), 10);
        add(text, label("\"" + PlugPort.SPONSOR + "\" is a trade name. The licence gives no right to use it.",
                Font.PLAIN, 10), 0);

        JButton ok = new JButton("OK");
        ok.addActionListener(e -> d.dispose());
        JPanel buttons = new JPanel();
        buttons.add(ok);
        d.add(text, BorderLayout.CENTER);
        d.add(buttons, BorderLayout.SOUTH);
        d.getRootPane().setDefaultButton(ok);
        d.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
        d.setResizable(false);
        d.pack();
        d.setLocationRelativeTo(owner);
        d.setVisible(true);
    }

    private static void add(JPanel p, JLabel l, int gapBelow) {
        l.setAlignmentX(Component.CENTER_ALIGNMENT);
        p.add(l);
        p.add(Box.createVerticalStrut(gapBelow));
    }

    private static JLabel label(String s, int style, int size) {
        JLabel l = new JLabel(s);
        l.setFont(l.getFont().deriveFont(style, (float) size));
        return l;
    }

    private static JLabel link() {
        JLabel l = new JLabel("<html><a href=''>" + PlugPort.SPONSOR_URL.replace("https://", "") + "</a></html>");
        l.setToolTipText(PlugPort.SPONSOR_URL);
        l.setMaximumSize(l.getPreferredSize());    // HTML labels stretch, which would leave it off-centre
        l.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        l.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                try {
                    Desktop.getDesktop().browse(URI.create(PlugPort.SPONSOR_URL));
                } catch (Exception ignored) {
                    // No browser available. The address is on screen.
                }
            }
        });
        return l;
    }
}
