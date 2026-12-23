package com.ikaris.core.gui;

import com.ikaris.core.IkarisBrand;

import javax.imageio.ImageIO;
import javax.swing.BorderFactory;
import javax.swing.ImageIcon;
import javax.swing.JComponent;
import javax.swing.JEditorPane;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.JTextPane;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.border.Border;
import javax.swing.border.TitledBorder;
import javax.swing.text.AbstractDocument;
import javax.swing.text.AttributeSet;
import javax.swing.text.BadLocationException;
import javax.swing.text.DocumentFilter;
import javax.swing.text.Element;
import javax.swing.text.JTextComponent;
import javax.swing.text.MutableAttributeSet;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.Style;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyleContext;
import javax.swing.text.StyledDocument;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Cursor;
import java.awt.Desktop;
import java.awt.Font;
import java.awt.Image;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.net.URI;

/**
 * Applies IkarisMC's obsidian dark theme and header bar to the desktop Swing server GUI.
 */
public final class IkarisGuiTheme {

    private static final Color BG_DARK = new Color(0x0F, 0x11, 0x1A);
    private static final Color BG_PANEL = new Color(0x17, 0x1A, 0x26);
    private static final Color BG_INPUT = new Color(0x1E, 0x22, 0x33);
    private static final Color TEXT_PRIMARY = new Color(0xE2, 0xE8, 0xF0);
    private static final Color TEXT_MUTED = new Color(0x94, 0xA3, 0xB8);
    private static final Color ACCENT_CYAN = new Color(0x2D, 0xD4, 0xBF);
    private static final Color STATUS_GOOD = new Color(0x34, 0xD3, 0x99);
    private static final Color STATUS_WARN = new Color(0xFB, 0xBF, 0x24);
    private static final Color STATUS_BAD = new Color(0xF8, 0x71, 0x71);
    private static final Color BORDER_SUBTLE = new Color(0x2A, 0x30, 0x45);

    private IkarisGuiTheme() {}

    public static void apply(JFrame frame) {
        if (frame == null) return;
        SwingUtilities.invokeLater(() -> {
            try {
                IkarisBrand.verifyIntegrity();
                frame.setTitle("IkarisMC " + IkarisBrand.VERSION + " — " + IkarisBrand.madeBy());
                BufferedImage logo = loadLogo();
                if (logo != null) {
                    frame.setIconImage(logo);
                }
                Container cp = frame.getContentPane();
                cp.setBackground(BG_DARK);
                if (cp.getLayout() instanceof BorderLayout bl) {
                    Component north = bl.getLayoutComponent(BorderLayout.NORTH);
                    if (north != null) cp.remove(north);
                    cp.add(buildHeader(frame, logo), BorderLayout.NORTH);
                }
                styleTree(cp);
                frame.revalidate();
                frame.repaint();
            } catch (Throwable ignored) {}
        });
    }

    private static BufferedImage loadLogo() {
        try (var in = IkarisGuiTheme.class.getResourceAsStream("/ikaris-logo.png")) {
            return in != null ? ImageIO.read(in) : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static JPanel buildHeader(JFrame frame, BufferedImage logo) {
        JPanel header = new JPanel(new BorderLayout(12, 6));
        header.setBackground(BG_PANEL);
        // Thin top accent bar for unmistakable IkarisMC visual identity
        header.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(2, 0, 0, 0, ACCENT_CYAN),
                BorderFactory.createCompoundBorder(
                        BorderFactory.createMatteBorder(0, 0, 1, 0, BORDER_SUBTLE),
                        BorderFactory.createEmptyBorder(10, 14, 8, 14)
                )
        ));

        JPanel left = new JPanel(new BorderLayout(10, 0));
        left.setOpaque(false);
        if (logo != null) {
            Image scaled = logo.getScaledInstance(34, 34, Image.SCALE_SMOOTH);
            left.add(new JLabel(new ImageIcon(scaled)), BorderLayout.WEST);
        }

        JPanel titles = new JPanel(new BorderLayout());
        titles.setOpaque(false);
        JLabel title = new JLabel("IkarisMC Server Console");
        title.setForeground(TEXT_PRIMARY);
        title.setFont(new Font("SansSerif", Font.BOLD, 15));
        JLabel sub = new JLabel("v" + IkarisBrand.VERSION + "  •  Paper/Leaf 26.3 API  •  " + IkarisBrand.madeBy());
        sub.setForeground(TEXT_MUTED);
        sub.setFont(new Font("SansSerif", Font.PLAIN, 11));
        titles.add(title, BorderLayout.NORTH);
        titles.add(sub, BorderLayout.SOUTH);
        left.add(titles, BorderLayout.CENTER);

        JLabel link = new JLabel(IkarisBrand.creator() + " \u2197", SwingConstants.RIGHT);
        link.setForeground(ACCENT_CYAN);
        link.setFont(new Font("SansSerif", Font.BOLD, 12));
        link.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        link.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                try {
                    if (Desktop.isDesktopSupported()) {
                        Desktop.getDesktop().browse(new URI("https://youtube.com/@igrisyt1"));
                    }
                } catch (Throwable ignored) {}
            }
        });

        JPanel topRow = new JPanel(new BorderLayout(12, 0));
        topRow.setOpaque(false);
        topRow.add(left, BorderLayout.WEST);
        topRow.add(link, BorderLayout.EAST);

        // Live read-only telemetry pill strip (updates every 2s from cached snapshots)
        JPanel pills = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEFT, 6, 0));
        pills.setOpaque(false);
        JLabel tpsPill = makePill("TPS --");
        JLabel msptPill = makePill("MSPT --");
        JLabel smoothPill = makePill("Smooth --/100");
        JLabel heapPill = makePill("Heap --%");
        JLabel playersPill = makePill("Players 0");
        pills.add(tpsPill);
        pills.add(msptPill);
        pills.add(smoothPill);
        pills.add(heapPill);
        pills.add(playersPill);

        javax.swing.Timer timer = new javax.swing.Timer(2000, e -> updateTelemetryPills(
                tpsPill, msptPill, smoothPill, heapPill, playersPill));
        timer.setInitialDelay(1000);
        timer.start();
        frame.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override public void windowClosing(java.awt.event.WindowEvent e) { timer.stop(); }
            @Override public void windowClosed(java.awt.event.WindowEvent e) { timer.stop(); }
        });

        header.add(topRow, BorderLayout.CENTER);
        header.add(pills, BorderLayout.SOUTH);
        return header;
    }

    private static JLabel makePill(String text) {
        JLabel pill = new JLabel(text);
        pill.setOpaque(true);
        pill.setBackground(BG_INPUT);
        pill.setForeground(TEXT_PRIMARY);
        pill.setFont(new Font("SansSerif", Font.BOLD, 11));
        pill.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(BORDER_SUBTLE),
                BorderFactory.createEmptyBorder(2, 8, 2, 8)
        ));
        return pill;
    }

    private static void updateTelemetryPills(JLabel tpsPill, JLabel msptPill, JLabel smoothPill, JLabel heapPill, JLabel playersPill) {
        try {
            Runtime rt = Runtime.getRuntime();
            long usedMb = Math.max(0L, (rt.totalMemory() - rt.freeMemory()) / (1024L * 1024L));
            long maxMb = Math.max(1L, rt.maxMemory() / (1024L * 1024L));
            long pct = Math.min(100L, Math.round((usedMb * 100.0) / maxMb));
            heapPill.setText("Heap " + pct + "% (" + usedMb + " MB)");
            heapPill.setForeground(pct >= 88 ? STATUS_BAD : (pct >= 72 ? STATUS_WARN : TEXT_PRIMARY));
        } catch (Throwable ignored) {}
        try {
            var snap = com.ikaris.core.concurrent.IkarisTickProfiler.cached();
            int smooth = snap.smoothnessScore();
            smoothPill.setText("Smooth " + smooth + "/100");
            smoothPill.setForeground(smooth >= 85 ? STATUS_GOOD : (smooth >= 60 ? STATUS_WARN : STATUS_BAD));
        } catch (Throwable ignored) {}
        try {
            if (org.bukkit.Bukkit.getServer() == null) return;
            double[] tps = org.bukkit.Bukkit.getTPS();
            double curTps = tps.length > 0 ? Math.min(20.0, tps[0]) : 20.0;
            double mspt = org.bukkit.Bukkit.getAverageTickTime();
            int online = org.bukkit.Bukkit.getOnlinePlayers().size();
            tpsPill.setText(String.format("TPS %.1f", curTps));
            tpsPill.setForeground(curTps >= 19.0 ? STATUS_GOOD : (curTps >= 16.0 ? STATUS_WARN : STATUS_BAD));
            msptPill.setText(String.format("MSPT %.1fms", mspt));
            msptPill.setForeground(mspt <= 35.0 ? STATUS_GOOD : (mspt <= 48.0 ? STATUS_WARN : STATUS_BAD));
            playersPill.setText("Players " + online);
        } catch (Throwable ignored) {}
    }

    private static void styleTree(Component c) {
        if (c instanceof JPanel p) {
            if (p.getBackground().getRed() > 200 || p.getBackground().equals(Color.WHITE)) {
                p.setBackground(BG_DARK);
            }
        } else if (c instanceof JScrollPane sp) {
            sp.setBackground(BG_PANEL);
            sp.setOpaque(true);
            sp.getViewport().setBackground(BG_PANEL);
            sp.getViewport().setOpaque(true);
            sp.setBorder(BorderFactory.createLineBorder(BORDER_SUBTLE));
        } else if (c instanceof JTextField tf) {
            tf.setBackground(BG_INPUT);
            tf.setForeground(TEXT_PRIMARY);
            tf.setCaretColor(ACCENT_CYAN);
            tf.setSelectedTextColor(BG_DARK);
            tf.setSelectionColor(ACCENT_CYAN);
            tf.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(ACCENT_CYAN),
                    BorderFactory.createEmptyBorder(4, 8, 4, 8)
            ));
        } else if (c instanceof JTextComponent tc) {
            styleLogComponent(tc);
        } else if (c instanceof JList<?> list) {
            list.setBackground(BG_PANEL);
            list.setForeground(TEXT_PRIMARY);
        } else if (c instanceof JLabel lbl) {
            Color fg = lbl.getForeground();
            if (!fg.equals(ACCENT_CYAN) && !fg.equals(TEXT_MUTED)) {
                lbl.setForeground(TEXT_PRIMARY);
            }
        }

        if (c instanceof JComponent jc) {
            Border b = jc.getBorder();
            if (b instanceof TitledBorder tb) {
                tb.setTitleColor(ACCENT_CYAN);
                tb.setBorder(BorderFactory.createLineBorder(BORDER_SUBTLE));
            }
        }

        if (c instanceof Container cont) {
            for (Component child : cont.getComponents()) {
                styleTree(child);
            }
        }
    }

    private static void styleLogComponent(JTextComponent tc) {
        tc.setOpaque(true);
        tc.setBackground(BG_PANEL);
        tc.setForeground(TEXT_PRIMARY);
        tc.setDisabledTextColor(TEXT_PRIMARY);
        tc.setCaretColor(ACCENT_CYAN);
        tc.setSelectedTextColor(BG_DARK);
        tc.setSelectionColor(ACCENT_CYAN);
        tc.setFont(new Font("Consolas", Font.PLAIN, 12));

        if (tc instanceof JEditorPane ep) {
            ep.putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, Boolean.TRUE);
        }

        if (tc instanceof JTextPane tp && tp.getDocument() instanceof StyledDocument sd) {
            Style def = sd.getStyle(StyleContext.DEFAULT_STYLE);
            if (def != null) {
                StyleConstants.setForeground(def, TEXT_PRIMARY);
                StyleConstants.setBackground(def, BG_PANEL);
            }
            recolorExistingDocument(sd);
        }

        if (tc.getDocument() instanceof AbstractDocument doc
                && !Boolean.TRUE.equals(tc.getClientProperty("ikaris.logFilterInstalled"))) {
            tc.putClientProperty("ikaris.logFilterInstalled", Boolean.TRUE);
            doc.setDocumentFilter(new DarkLogDocumentFilter());
        }
    }

    private static void recolorExistingDocument(StyledDocument sd) {
        int len = sd.getLength();
        int pos = 0;
        while (pos < len) {
            Element el = sd.getCharacterElement(pos);
            int end = Math.min(len, el.getEndOffset());
            AttributeSet attrs = el.getAttributes();
            Color fg = attrs != null && attrs.isDefined(StyleConstants.Foreground)
                    ? StyleConstants.getForeground(attrs)
                    : null;
            Color fixed = brightenForDarkBg(fg);
            if (fg == null || !fixed.equals(fg)) {
                SimpleAttributeSet sas = new SimpleAttributeSet();
                StyleConstants.setForeground(sas, fixed);
                sd.setCharacterAttributes(pos, Math.max(1, end - pos), sas, false);
            }
            pos = Math.max(pos + 1, end);
        }
    }

    private static Color brightenForDarkBg(Color c) {
        if (c == null) return TEXT_PRIMARY;
        int r = c.getRed();
        int g = c.getGreen();
        int b = c.getBlue();
        // Neutral dark/black/gray text -> crisp off-white
        if (Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b)) < 25 && Math.max(r, Math.max(g, b)) < 160) {
            return TEXT_PRIMARY;
        }
        double lum = 0.299 * r + 0.587 * g + 0.114 * b;
        if (lum >= 135.0) return c;
        // Lift dark colored log lines (e.g. dark red/blue/green) so they remain legible on BG_PANEL
        double scale = Math.min(2.6, 155.0 / Math.max(20.0, lum));
        int nr = Math.min(245, (int) Math.round(r * scale + 35));
        int ng = Math.min(245, (int) Math.round(g * scale + 35));
        int nb = Math.min(245, (int) Math.round(b * scale + 35));
        return new Color(nr, ng, nb);
    }

    private static final class DarkLogDocumentFilter extends DocumentFilter {
        @Override
        public void insertString(FilterBypass fb, int offset, String string, AttributeSet attr) throws BadLocationException {
            super.insertString(fb, offset, string, fixAttrs(attr));
        }

        @Override
        public void replace(FilterBypass fb, int offset, int length, String text, AttributeSet attrs) throws BadLocationException {
            super.replace(fb, offset, length, text, fixAttrs(attrs));
        }

        private static AttributeSet fixAttrs(AttributeSet attrs) {
            if (attrs == null) {
                SimpleAttributeSet sas = new SimpleAttributeSet();
                StyleConstants.setForeground(sas, TEXT_PRIMARY);
                return sas;
            }
            Color fg = attrs.isDefined(StyleConstants.Foreground)
                    ? StyleConstants.getForeground(attrs)
                    : null;
            Color fixed = brightenForDarkBg(fg);
            if (fg != null && fixed.equals(fg)) {
                return attrs;
            }
            MutableAttributeSet copy = new SimpleAttributeSet(attrs);
            StyleConstants.setForeground(copy, fixed);
            return copy;
        }
    }
}
