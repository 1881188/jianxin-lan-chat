package com.team.chat.client.ui;

import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.LayoutManager;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.geom.Area;
import java.awt.geom.Ellipse2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.DoubleConsumer;
import javax.imageio.ImageIO;
import javax.swing.Icon;
import javax.swing.JPanel;

/** Image materials and a shared coordinate system for the reference postal design. */
final class ReferenceSkin {
    static final int DESIGN_WIDTH = 1536;
    static final int DESIGN_HEIGHT = 1024;
    private static final Color LETTERBOX = new Color(0xF3F2EF);
    private static final String ROOT = "/com/team/chat/client/postal/";

    private ReferenceSkin() { }

    /** The same unprinted cream stock used by the main chat, for native dialog controls. */
    static void paperTexture(Graphics2D graphics, int width, int height) {
        graphics.drawImage(Scene.IMAGE,0,0,width,height,610,240,1150,505,null);
    }

    /** Returns an independent graphics context; the caller must dispose it. */
    static Graphics2D quality(Graphics graphics) {
        Graphics2D g = (Graphics2D) graphics.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        return g;
    }

    /** 0: cream bubble; 1: lilac bubble; 2: selected contact; 3: terracotta button. */
    static void surface(Graphics2D graphics, int type, int width, int height) {
        requireIndex(type, "surface");
        if (width <= 0 || height <= 0) return;
        BufferedImage image = Surfaces.IMAGES[type];
        Graphics2D g = quality(graphics);
        try {
            // Corners retain their aspect ratio. Taller message bodies grow through the centre,
            // rather than enlarging their torn corners along with the number of text lines.
            int sourceEdge = Math.max(1, Math.min(Math.min(image.getWidth(), image.getHeight()) / 3,
                    (int) Math.round(image.getHeight() * .24)));
            int designHeight = type == 2 ? 116 : 84;
            int designEdge = type == 2 ? 23 : 20;
            int destinationEdge = Math.max(1, (int) Math.round(designEdge * Math.min(1., height / (double) designHeight)));
            destinationEdge = Math.min(destinationEdge, Math.min(width, height) / 2);
            int[] sx = {0, sourceEdge, image.getWidth() - sourceEdge, image.getWidth()};
            int[] sy = {0, sourceEdge, image.getHeight() - sourceEdge, image.getHeight()};
            int[] dx = {0, destinationEdge, width - destinationEdge, width};
            int[] dy = {0, destinationEdge, height - destinationEdge, height};
            for (int row = 0; row < 3; row++) {
                for (int col = 0; col < 3; col++) {
                    if (dx[col] == dx[col + 1] || dy[row] == dy[row + 1]) continue;
                    g.drawImage(image, dx[col], dy[row], dx[col + 1], dy[row + 1],
                            sx[col], sy[row], sx[col + 1], sy[row + 1], null);
                }
            }
        } finally {
            g.dispose();
        }
    }

    /** Avatar order is fox, moon, flower, town. Sizes are actual component pixels. */
    static Icon avatar(int index, int size, boolean round) {
        requireIndex(index, "avatar");
        requireSize(size);
        return new Icon() {
            @Override public int getIconWidth() { return size; }
            @Override public int getIconHeight() { return size; }
            @Override public void paintIcon(Component component, Graphics graphics, int x, int y) {
                BufferedImage source = index == 0 ? Fox.IMAGES[0] : Avatars.IMAGES[index];
                Graphics2D g = quality(graphics);
                try {
                    g.translate(x, y);
                    if (!round) {
                        contain(g, source, size, size);
                        return;
                    }
                    double edge = Math.max(.6, size * .014);
                    double diameter = size - edge * 4;
                    double centre = size / 2.;
                    Area rim = new Area(new Ellipse2D.Double(edge * 2, edge, diameter, diameter));
                    // Small punched holes give the circular avatar the same postal edge as a stamp.
                    int holes = 30;
                    double radius = diameter / 2.;
                    for (int i = 0; i < holes; i++) {
                        double angle = i * Math.PI * 2 / holes;
                        double px = centre + Math.cos(angle) * radius;
                        double py = edge + radius + Math.sin(angle) * radius;
                        rim.subtract(new Area(new Ellipse2D.Double(px - edge, py - edge, edge * 2, edge * 2)));
                    }
                    g.translate(0, edge * 1.4);
                    g.setColor(new Color(93, 58, 35, 40));
                    g.fill(rim);
                    g.translate(0, -edge * 1.4);
                    g.setColor(new Color(0xFFF4E3));
                    g.fill(rim);
                    int padding = Math.max(2, (int) Math.round(size * .075));
                    g.clip(new Ellipse2D.Double(padding, padding - edge, size - padding * 2., size - padding * 2.));
                    // Omit the source's square paper frame inside the circular portrait.
                    int inset = (int) Math.round(Math.min(source.getWidth(), source.getHeight()) * .095);
                    g.drawImage(source, padding, padding - (int) Math.round(edge), size - padding, size - padding,
                            inset, inset, source.getWidth() - inset, source.getHeight() - inset, null);
                } finally {
                    g.dispose();
                }
            }
        };
    }

    static Icon greeting(int size) {
        requireSize(size);
        return new Icon() {
            @Override public int getIconWidth() { return size; }
            @Override public int getIconHeight() { return size; }
            @Override public void paintIcon(Component component, Graphics graphics, int x, int y) {
                Graphics2D g = quality(graphics);
                try {
                    g.translate(x, y);
                    contain(g, Fox.IMAGES[1], size, size);
                } finally {
                    g.dispose();
                }
            }
        };
    }

    /** Ordinary layout-managed panel with the same aspect-preserving scene background. */
    static JPanel canvas(LayoutManager layout) {
        JPanel panel = new JPanel(layout) {
            @Override protected void paintComponent(Graphics graphics) {
                super.paintComponent(graphics);
                paintScene(this, graphics);
            }
        };
        panel.setOpaque(true);
        panel.setBackground(LETTERBOX);
        return panel;
    }

    /**
     * Positions native child controls in the 1536 x 1024 design coordinate space.
     * Place the children of this canvas directly; their own nested layouts remain native Swing.
     * All methods, like other Swing component mutations, should run on the event dispatch thread.
     */
    static final class Canvas extends JPanel implements LayoutManager {
        private final boolean group;
        private final Map<Component, Rectangle> placements = new IdentityHashMap<>();
        private final List<DoubleConsumer> scaleListeners = new ArrayList<>();
        private double currentScale = 1.;

        Canvas() { this(false); }

        Canvas(boolean group) {
            super(null);
            this.group = group;
            setLayout(this);
            setOpaque(true);
            setBackground(LETTERBOX);
        }

        void place(Component component, int x, int y, int width, int height) {
            Objects.requireNonNull(component, "component");
            if (width < 0 || height < 0) throw new IllegalArgumentException("Negative reference component size");
            placements.put(component, new Rectangle(x, y, width, height));
            if (component.getParent() != this) add(component);
            revalidate();
            repaint();
        }

        /** Called once on registration, then only when the layout's scale changes. */
        void onScale(DoubleConsumer listener) {
            Objects.requireNonNull(listener, "listener");
            scaleListeners.add(listener);
            listener.accept(currentScale);
        }

        double scale() { return currentScale; }

        @Override protected void paintComponent(Graphics graphics) {
            super.paintComponent(graphics);
            paintScene(this, graphics, group);
        }

        @Override public void addLayoutComponent(String name, Component component) { }

        @Override public void removeLayoutComponent(Component component) {
            placements.remove(component);
        }

        @Override public Dimension preferredLayoutSize(Container parent) {
            Insets insets = parent.getInsets();
            return new Dimension(DESIGN_WIDTH + insets.left + insets.right,
                    DESIGN_HEIGHT + insets.top + insets.bottom);
        }

        @Override public Dimension minimumLayoutSize(Container parent) {
            Insets insets = parent.getInsets();
            return new Dimension(DESIGN_WIDTH / 2 + insets.left + insets.right,
                    DESIGN_HEIGHT / 2 + insets.top + insets.bottom);
        }

        @Override public void layoutContainer(Container parent) {
            View view = view(parent);
            if (view.scale <= 0) return;
            if (Math.abs(currentScale - view.scale) > 1e-9) {
                currentScale = view.scale;
                // Font/icon changes may request a later layout; the scale guard prevents a loop.
                for (DoubleConsumer listener : List.copyOf(scaleListeners)) listener.accept(currentScale);
            }
            for (Component component : parent.getComponents()) {
                Rectangle design = placements.get(component);
                if (design == null) continue;
                int x = view.x + (int) Math.round(design.x * view.scale);
                int y = view.y + (int) Math.round(design.y * view.scale);
                int right = view.x + (int) Math.round((design.x + design.width) * view.scale);
                int bottom = view.y + (int) Math.round((design.y + design.height) * view.scale);
                component.setBounds(x, y, Math.max(0, right - x), Math.max(0, bottom - y));
            }
        }
    }

    private static void paintScene(Container component, Graphics graphics) {
        paintScene(component, graphics, false);
    }

    private static void paintScene(Container component, Graphics graphics, boolean group) {
        View view = view(component);
        if (view.scale <= 0) return;
        Graphics2D g = quality(graphics);
        try {
            // The landscape and the sidebar share the approved outer corner silhouette.
            // The scene fills a rectangular canvas. Paper edges and any inner
            // corner treatment are drawn in the artwork, without an outer mask.
            g.drawImage(group ? GroupScene.IMAGE : Scene.IMAGE, view.x, view.y,
                    (int) Math.round(DESIGN_WIDTH * view.scale),
                    (int) Math.round(DESIGN_HEIGHT * view.scale), null);
            if (!group) {
                g.translate(view.x, view.y);
                g.scale(view.scale, view.scale);
                paintMainLayout(g);
            }
        } finally {
            g.dispose();
        }
    }

    /** Move only the two paper slots; keep the approved landscape and fox artwork intact. */
    private static void paintMainLayout(Graphics2D g) {
        g.drawImage(Header.IMAGE,1252,70,null);
        // The search button is a native paper control; no stamp pixels are copied with it.
        g.drawImage(WritingTray.IMAGE,420,764,null);
    }

    private static BufferedImage writingTray() {
        BufferedImage scene=Scene.IMAGE;
        BufferedImage tray=new BufferedImage(1100,186,BufferedImage.TYPE_INT_ARGB);
        for(int y=764;y<950;y++)for(int x=420;x<1520;x++){
            // Reflow one continuous sheet instead of pasting a repeated paper strip.
            // The top transition stays in blank paper; the bottom edge remains fixed.
            double vertical=y<788?(y-764)/24.0:y<918?1.0:(950-y)/32.0;
            double horizontal=Math.min(smoothEdge((x-420)/38.0),smoothEdge((1520-x)/34.0));
            double sourceY=y+24*vertical*horizontal;
            int top=(int)sourceY;
            double fraction=sourceY-top;
            int first=scene.getRGB(x,top),second=scene.getRGB(x,top+1);
            int color=0xFF000000;
            for(int shift=0;shift<=16;shift+=8){
                int channel=(int)Math.round(((first>>shift)&255)*(1-fraction)+((second>>shift)&255)*fraction);
                color|=channel<<shift;
            }
            tray.setRGB(x-420,y-764,color);
        }
        return tray;
    }

    private static double smoothEdge(double distance) {
        double value=Math.max(0,Math.min(1,distance));
        return value*value*(3-2*value);
    }

    /** The artwork's stamp was hidden by its old button; keep a complete, independent stamp. */
    private static BufferedImage headerPaper() {
        BufferedImage paper = new BufferedImage(256,126,BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = paper.createGraphics();
        g.drawImage(Scene.IMAGE,0,0,256,126,980,70,1236,196,null);
        g.dispose();
        // Blend the replacement paper into the unchanged header instead of leaving a patch edge.
        for(int y=0;y<paper.getHeight();y++)for(int x=0;x<paper.getWidth();x++){
            int edge=Math.min(Math.min(x,y),paper.getHeight()-1-y);
            int alpha=Math.min(255,Math.max(0,edge*255/6));
            paper.setRGB(x,y,(alpha<<24)|(paper.getRGB(x,y)&0xFFFFFF));
        }
        g=paper.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
        g.translate(-1252,-70);
        g.setColor(new Color(142,121,133,55));
        g.setStroke(new java.awt.BasicStroke(2.5f));g.drawOval(1380,76,100,100);
        g.setStroke(new java.awt.BasicStroke(1.3f));g.drawOval(1386,82,88,88);
        Graphics2D envelope=(Graphics2D)g.create();
        envelope.rotate(Math.toRadians(-18),1430,123);
        envelope.setStroke(new java.awt.BasicStroke(2));
        envelope.drawRect(1410,110,40,25);
        envelope.drawLine(1410,110,1430,125);envelope.drawLine(1450,110,1430,125);
        envelope.drawLine(1410,135,1423,121);envelope.drawLine(1450,135,1437,121);
        envelope.dispose();
        // Small worn marks along the top ring retain the faint printed-ink appearance.
        for(int i=0;i<18;i++){
            double angle=Math.toRadians(203+i*7.5);
            g.drawLine((int)(1430+42*Math.cos(angle)),(int)(126+42*Math.sin(angle)),
                    (int)(1430+45*Math.cos(angle)),(int)(126+45*Math.sin(angle)));
        }
        g.setStroke(new java.awt.BasicStroke(2.5f,java.awt.BasicStroke.CAP_ROUND,java.awt.BasicStroke.JOIN_ROUND));
        for(int y=137;y<=173;y+=12){
            java.awt.geom.Path2D wave=new java.awt.geom.Path2D.Double();
            wave.moveTo(1426,y);wave.curveTo(1450,y+8,1455,y-17,1479,y-13);wave.curveTo(1493,y-11,1497,y-3,1508,y-6);g.draw(wave);
        }
        g.dispose();
        return paper;
    }

    private record View(int x, int y, double scale) { }

    private static View view(Container component) {
        Insets insets = component.getInsets();
        int width = Math.max(0, component.getWidth() - insets.left - insets.right);
        int height = Math.max(0, component.getHeight() - insets.top - insets.bottom);
        double scale = Math.min(width / (double) DESIGN_WIDTH, height / (double) DESIGN_HEIGHT);
        return new View(insets.left + (int) Math.round((width - DESIGN_WIDTH * scale) / 2.),
                insets.top + (int) Math.round((height - DESIGN_HEIGHT * scale) / 2.), scale);
    }

    private static void contain(Graphics2D g, BufferedImage image, int width, int height) {
        double scale = Math.min(width / (double) image.getWidth(), height / (double) image.getHeight());
        int w = Math.max(1, (int) Math.round(image.getWidth() * scale));
        int h = Math.max(1, (int) Math.round(image.getHeight() * scale));
        g.drawImage(image, (width - w) / 2, (height - h) / 2, w, h, null);
    }

    private static BufferedImage load(String name) {
        String path = ROOT + name;
        try (var stream = ReferenceSkin.class.getResourceAsStream(path)) {
            if (stream == null) throw new IOException("Missing reference skin resource: " + path);
            BufferedImage image = ImageIO.read(stream);
            if (image == null) throw new IOException("Unreadable reference skin image: " + path);
            return image;
        } catch (IOException e) {
            throw new IllegalStateException("Cannot load postal reference artwork: " + path, e);
        }
    }

    private static BufferedImage[] grid(String name) {
        BufferedImage atlas = load(name);
        if (atlas.getWidth() < 4 || atlas.getHeight() < 4)
            throw new IllegalStateException("Reference atlas is too small for a 2 x 2 grid: " + name);
        BufferedImage[] images = new BufferedImage[4];
        for (int i = 0; i < images.length; i++) {
            int x = (i % 2) * atlas.getWidth() / 2;
            int y = (i / 2) * atlas.getHeight() / 2;
            int right = ((i % 2) + 1) * atlas.getWidth() / 2;
            int bottom = ((i / 2) + 1) * atlas.getHeight() / 2;
            images[i] = trim(atlas.getSubimage(x, y, right - x, bottom - y), name + " cell " + i);
        }
        return images;
    }

    private static BufferedImage[] surfaces() {
        String name = "reference-surfaces-v4.png";
        BufferedImage atlas = load(name);
        // The selected card is wider than the other atlas cells. Split at the empty
        // gap after that card, so its right-hand creases and shadow remain intact.
        Rectangle[] cells = {
                new Rectangle(0, 0, 768, 512), new Rectangle(768, 0, 768, 512),
                new Rectangle(0, 512, 848, 512), new Rectangle(848, 512, 688, 512)
        };
        if (atlas.getWidth() != 1536 || atlas.getHeight() != 1024)
            throw new IllegalStateException("Unexpected dimensions for reference surface atlas: " + name);
        BufferedImage[] images = new BufferedImage[cells.length];
        for (int i = 0; i < cells.length; i++) {
            Rectangle cell = cells[i];
            images[i] = trim(atlas.getSubimage(cell.x, cell.y, cell.width, cell.height), name + " cell " + i);
        }
        return images;
    }

    /** Trims empty alpha padding at runtime, including atlas cells with different artwork sizes. */
    private static BufferedImage trim(BufferedImage image, String name) {
        int left = image.getWidth(), top = image.getHeight(), right = -1, bottom = -1;
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                if ((image.getRGB(x, y) >>> 24) <= (name.contains("surfaces")?48:16)) continue;
                left = Math.min(left, x);
                right = Math.max(right, x);
                top = Math.min(top, y);
                bottom = Math.max(bottom, y);
            }
        }
        if (right < left || bottom < top) throw new IllegalStateException("Reference image has no visible artwork: " + name);
        left = Math.max(0, left - 2);
        top = Math.max(0, top - 2);
        right = Math.min(image.getWidth() - 1, right + 2);
        bottom = Math.min(image.getHeight() - 1, bottom + 2);
        return image.getSubimage(left, top, right - left + 1, bottom - top + 1);
    }

    private static void requireIndex(int index, String kind) {
        if (index < 0 || index > 3) throw new IllegalArgumentException("Reference " + kind + " index must be 0..3: " + index);
    }

    private static void requireSize(int size) {
        if (size < 1) throw new IllegalArgumentException("Reference icon size must be positive: " + size);
    }

    // Separate lazy holders allow layout code to load independently while assets are being prepared.
    private static final class Scene {
        private static final BufferedImage IMAGE = load("reference-scene-v7.png");
    }
    private static final class Header {
        private static final BufferedImage IMAGE = headerPaper();
    }
    private static final class WritingTray {
        private static final BufferedImage IMAGE = writingTray();
    }
    private static final class GroupScene {
        private static final BufferedImage IMAGE = load("reference-group-scene-v1.png");
    }
    private static final class Avatars {
        private static final BufferedImage[] IMAGES = grid("reference-avatars-v3.png");
    }
    private static final class Surfaces {
        private static final BufferedImage[] IMAGES = surfaces();
    }
    /** The fox portrait and greeting share the login illustration's matte orange paper. */
    private static final class Fox {
        private static final BufferedImage[] IMAGES = loadFox();

        private static BufferedImage[] loadFox() {
            String name = "reference-fox-v5.png";
            BufferedImage atlas = load(name);
            if (atlas.getWidth() != 1536 || atlas.getHeight() != 1024)
                throw new IllegalStateException("Unexpected dimensions for fox atlas: " + name);
            return new BufferedImage[] {
                    trim(atlas.getSubimage(0, 0, 768, 1024), name + " portrait"),
                    trim(atlas.getSubimage(768, 0, 768, 1024), name + " greeting")
            };
        }
    }
}
