/*
 * PlugPort - a small serial port library for Java, with plug and unplug detection.
 * Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
 * Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
 */
package tester;

import java.awt.BorderLayout;
import java.awt.Cursor;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import javax.swing.*;
import stark.plugport.*;

public class PlugPortTester {
    private static final String[] ENDINGS = {"", "\n", "\r", "\r\n"};

    private final JFrame frame = new JFrame("PlugPort Tester");
    private final DefaultComboBoxModel<PortInfo> ports = new DefaultComboBoxModel<>();
    private final JComboBox<Integer> baud = new JComboBox<>(new Integer[]{
        9600, 19200, 38400, 57600, 74880, 115200, 230400, 460800, 921600});
    private final JButton openButton = new JButton("Open");
    private final JCheckBox dtr = new JCheckBox("DTR", true);
    private final JCheckBox rts = new JCheckBox("RTS", true);
    private final JCheckBox hex = new JCheckBox("Hex");
    private final JCheckBox echo = new JCheckBox("Echo", true);
    private final JTextArea log = new JTextArea(20, 60);
    private final JTextField input = new JTextField();
    private final JComboBox<String> ending = new JComboBox<>(new String[]{"No ending", "LF", "CR", "CR+LF"});
    private SerialPort port;    // used on the Swing thread

    // Receive state, used on the Swing thread
    private CharsetDecoder decoder;
    private byte[] partial;     // start of a character split between two reads
    private boolean lastCR;
    private int hexColumn;

    private PlugPortTester() {
        JPanel top = new JPanel();
        top.add(new JComboBox<>(ports));
        baud.setSelectedItem(115200);
        top.add(baud);
        top.add(dtr);
        top.add(rts);
        top.add(openButton);
        dtr.setToolTipText("Also used when opening. Turning DTR on resets an Uno or Nano.");
        rts.setToolTipText("Also used when opening. Turn off if RTS is wired straight to reset.");

        JButton clear = new JButton("Clear");
        JPanel options = new JPanel();
        options.add(ending);
        options.add(echo);
        options.add(hex);
        options.add(clear);
        ending.setSelectedIndex(1);
        JPanel bottom = new JPanel(new BorderLayout());
        bottom.add(input, BorderLayout.CENTER);
        bottom.add(options, BorderLayout.EAST);
        bottom.add(sponsorLabel(), BorderLayout.SOUTH);

        JMenuItem about = new JMenuItem("About " + PlugPort.NAME);
        about.addActionListener(e -> AboutDialog.show(frame));
        JMenu help = new JMenu("Help");
        help.add(about);
        JMenuBar menu = new JMenuBar();
        menu.add(help);
        frame.setJMenuBar(menu);
        frame.setIconImages(Arrays.asList(AppIcon.draw(16), AppIcon.draw(32), AppIcon.draw(64)));

        log.setEditable(false);
        frame.add(top, BorderLayout.NORTH);
        frame.add(new JScrollPane(log), BorderLayout.CENTER);
        frame.add(bottom, BorderLayout.SOUTH);

        openButton.addActionListener(e -> {
            if (port == null) open();
            else close();
        });
        dtr.addActionListener(e -> setLines());
        rts.addActionListener(e -> setLines());
        hex.addActionListener(e -> resetReceive());
        clear.addActionListener(e -> { log.setText(""); hexColumn = 0; });
        input.addActionListener(e -> send());

        PortWatcher.addListener(new PortListener() {
            @Override
            public void portAdded(PortInfo p) {
                SwingUtilities.invokeLater(() -> { refresh(); print("+ " + p); });
            }

            @Override
            public void portRemoved(PortInfo p) {
                SwingUtilities.invokeLater(() -> { refresh(); print("- " + p); });
            }

            @Override
            public void portChanged(PortInfo p) {
                SwingUtilities.invokeLater(() -> refresh());
            }
        });
        refresh();

        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        frame.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) { close(); }
        });
        frame.pack();
        frame.setLocationRelativeTo(null);
        frame.setVisible(true);
    }

    private JLabel sponsorLabel() {
        JLabel l = new JLabel("Sponsored by " + PlugPort.SPONSOR, SwingConstants.RIGHT);
        l.setFont(l.getFont().deriveFont(10f));
        l.setBorder(BorderFactory.createEmptyBorder(0, 0, 3, 8));
        l.setToolTipText("About " + PlugPort.NAME);
        l.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        l.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) { AboutDialog.show(frame); }
        });
        return l;
    }

    private void refresh() {
        PortInfo selected = (PortInfo) ports.getSelectedItem();
        ports.removeAllElements();
        for (PortInfo p : SerialPort.list()) {
            ports.addElement(p);
            if (selected != null && p.name.equals(selected.name)) ports.setSelectedItem(p);
        }
    }

    private void open() {
        PortInfo info = (PortInfo) ports.getSelectedItem();
        if (info == null) return;
        try {
            port = SerialPort.open(info.name, (Integer) baud.getSelectedItem(), 8,
                    SerialPort.STOP_1, SerialPort.PARITY_NONE, dtr.isSelected(), rts.isSelected());
        } catch (SerialException e) {
            print(e.getMessage());
            return;
        }
        resetReceive();
        openButton.setText("Close");
        print("Opened " + info.name);
        final SerialPort p = port;
        Thread reader = new Thread(() -> read(p), "serial-reader");
        reader.setDaemon(true);
        reader.start();
    }

    private void setLines() {
        if (port == null) return;
        try {
            port.setDTR(dtr.isSelected());
            port.setRTS(rts.isSelected());
        } catch (SerialException e) {
            print(e.getMessage());
        }
    }

    private void read(SerialPort p) {
        byte[] buf = new byte[1024];
        try {
            while (true) {
                int n = p.read(buf, 0, buf.length, 0);
                byte[] data = Arrays.copyOf(buf, n);
                SwingUtilities.invokeLater(() -> { if (port == p) received(data); });
            }
        } catch (SerialException e) {
            SwingUtilities.invokeLater(() -> {
                if (port != p) return;   // we closed it ourselves
                print(e.getMessage());
                close();
            });
        }
    }

    private void resetReceive() {
        decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPLACE)
                .onUnmappableCharacter(CodingErrorAction.REPLACE);
        partial = new byte[0];
        lastCR = false;
        startLine();
    }

    private void received(byte[] data) {
        append(hex.isSelected() ? toHex(data) : toText(data));
    }

    private String toHex(byte[] data) {
        StringBuilder out = new StringBuilder();
        for (byte b : data) {
            out.append(String.format("%02X", b & 0xFF));
            hexColumn = (hexColumn + 1) % 16;
            out.append(hexColumn == 0 ? '\n' : ' ');
        }
        return out.toString();
    }

    /** Decodes UTF-8 across reads. CR, LF and CR+LF each become one new line. */
    private String toText(byte[] data) {
        ByteBuffer in = ByteBuffer.allocate(partial.length + data.length);
        in.put(partial).put(data);
        in.flip();
        CharBuffer chars = CharBuffer.allocate(in.remaining() + 1);
        decoder.decode(in, chars, false);
        partial = new byte[in.remaining()];
        in.get(partial);
        chars.flip();
        StringBuilder out = new StringBuilder();
        while (chars.hasRemaining()) {
            char c = chars.get();
            if (c != '\n' || !lastCR) out.append(c == '\r' ? '\n' : c);
            lastCR = c == '\r';
        }
        return out.toString();
    }

    /** Sends on another thread, so a stalled device cannot freeze the window. */
    private void send() {
        if (port == null) return;
        final SerialPort p = port;
        final String text = input.getText();
        final byte[] data = (text + ENDINGS[ending.getSelectedIndex()]).getBytes(StandardCharsets.UTF_8);
        input.setEnabled(false);
        Thread sender = new Thread(() -> {
            String error = null;
            try {
                p.write(data, 0, data.length, 1000);
            } catch (SerialException e) {
                error = e.getMessage();
            }
            final String result = error;
            SwingUtilities.invokeLater(() -> sent(p, text, result));
        }, "serial-sender");
        sender.setDaemon(true);
        sender.start();
    }

    private void sent(SerialPort p, String text, String error) {
        input.setEnabled(true);
        input.requestFocusInWindow();
        if (error == null) {
            input.setText("");
            if (echo.isSelected()) print("> " + text);
        } else if (port == p) {
            print(error);
        }
    }

    private void close() {
        if (port == null) return;
        port.close();
        port = null;
        openButton.setText("Open");
        print("Closed");
        refresh();
    }

    /** Prints a message on its own line, even if received text stopped mid-line. */
    private void print(String line) {
        startLine();
        append(line + "\n");
    }

    private void startLine() {
        String text = log.getText();
        if (!text.isEmpty() && !text.endsWith("\n")) append("\n");
        hexColumn = 0;
    }

    private void append(String text) {
        log.append(text);
        if (log.getDocument().getLength() > 100000) log.replaceRange("", 0, 50000);
        log.setCaretPosition(log.getDocument().getLength());
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            try {
                new PlugPortTester();
            } catch (LinkageError e) {      // the DLL is missing or does not fit this Java
                e.printStackTrace();
                JOptionPane.showMessageDialog(null, e.getMessage(), "PlugPort Tester",
                        JOptionPane.ERROR_MESSAGE);
                System.exit(1);
            }
        });
    }
}
