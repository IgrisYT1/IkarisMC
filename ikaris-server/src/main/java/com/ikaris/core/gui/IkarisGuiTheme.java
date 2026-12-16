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
    private static final Color BORDER_SUBTLE = new Color(0x2A, 0x30, 0x45);

    private IkarisGuiTheme() {}

    public static void apply(JFrame frame) {
        if (frame == null) return;
        SwingUtilities.invokeLater(() -> {
            try {
                IkarisBrand.verifyIntegrity();
                frame.setTitle("Ikaris Minecraft Server");
                BufferedImage logo = loadLogo();
                if (logo != null) {
                    frame.setIconImage(logo);
                }
                Container cp = frame.getContentPane();
                cp.setBackground(BG_DARK);
                if (cp.getLayout() instanceof BorderLayout bl) {
                    Component north = bl.getLayoutComponent(BorderLayout.NORTH);
                    if (north != null) cp.remove(north);
                    cp.add(buildHeader(logo), BorderLayout.NORTH);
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

    private static JPanel buildHeader(BufferedImage logo) {
        JPanel header = new JPanel(new BorderLayout(12, 0));
        header.setBackground(BG_PANEL);
        header.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, BORDER_SUBTLE),
                BorderFactory.createEmptyBorder(10, 14, 10, 14)
        ));

        JPanel left = new JPanel(new BorderLayout(10, 0));
        left.setOpaque(false);
        if (logo != null) {
            Image scaled = logo.getScaledInstance(32, 32, Image.SCALE_SMOOTH);
            left.add(new JLabel(new ImageIcon(scaled)), BorderLayout.WEST);
        }

        JPanel titles = new JPanel(new BorderLayout());
        titles.setOpaque(false);
        JLabel title = new JLabel("Ikaris Minecraft Server");
        title.setForeground(TEXT_PRIMARY);
        title.setFont(new Font("SansSerif", Font.BOLD, 15));
        JLabel sub = new JLabel(IkarisBrand.SERVER_BRAND + " " + IkarisBrand.VERSION);
        sub.setForeground(TEXT_MUTED);
        sub.setFont(new Font("SansSerif", Font.PLAIN, 11));
        titles.add(title, BorderLayout.NORTH);
        titles.add(sub, BorderLayout.SOUTH);
        left.add(titles, BorderLayout.CENTER);

        JLabel link = new JLabel(IkarisBrand.creator(), SwingConstants.RIGHT);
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

        header.add(left, BorderLayout.WEST);
        header.add(link, BorderLayout.EAST);
        return header;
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
