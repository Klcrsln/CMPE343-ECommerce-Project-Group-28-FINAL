package util;

import javafx.scene.image.Image;
import javafx.scene.image.PixelReader;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

/**
 * Prepares photos for the try-on page.
 */
public final class Photos {

    /** Size of every try-on photo in pixels. */
    public static final int WIDTH = 768, HEIGHT = 1024;
    /** Longer side of a story photo. */
    private static final int MAX_STORY = 1600;
    /** Side of a profile photo. */
    private static final int PROFILE = 400;

    private Photos() {
    }

    /**
     * Fits a picture into a portrait photo on a plain background. The new file has no hidden data,
     * such as the place where the photo was taken.
     *
     * @param file         bytes of a PNG or JPEG file
     * @param quarterTurns number of turns to the right
     * @return JPEG file of 768x1024 pixels
     * @throws IOException if the file is not a readable picture
     */
    public static byte[] portrait(byte[] file, int quarterTurns) throws IOException {
        return draw(read(file), quarterTurns, WIDTH, HEIGHT);
    }

    /**
     * Prepares a photo for a story: its shape stays the same, but large photos become smaller.
     *
     * @param file         bytes of a PNG or JPEG file
     * @param quarterTurns number of turns to the right
     * @return JPEG file without hidden data
     * @throws IOException if the file is not a readable picture
     */
    public static byte[] story(byte[] file, int quarterTurns) throws IOException {
        BufferedImage source = read(file);
        double scale = Math.min(1, (double) MAX_STORY / Math.max(source.getWidth(), source.getHeight()));
        int width = (int) Math.max(1, Math.round(source.getWidth() * scale));
        int height = (int) Math.max(1, Math.round(source.getHeight() * scale));
        return quarterTurns % 2 == 0 ? draw(source, quarterTurns, width, height) : draw(source, quarterTurns, height, width);
    }

    /**
     * Cuts the middle of a picture out for a profile.
     *
     * @param file         bytes of a PNG or JPEG file
     * @param quarterTurns number of turns to the right
     * @return square JPEG file without hidden data
     * @throws IOException if the file is not a readable picture
     */
    public static byte[] square(byte[] file, int quarterTurns) throws IOException {
        BufferedImage source = read(file);
        int side = Math.min(source.getWidth(), source.getHeight());
        while (side > 2 * PROFILE) {
            source = half(source);
            side = Math.min(source.getWidth(), source.getHeight());
        }
        BufferedImage middle = source.getSubimage((source.getWidth() - side) / 2, (source.getHeight() - side) / 2, side, side);
        return draw(middle, quarterTurns, PROFILE, PROFILE);
    }

    private static BufferedImage read(byte[] file) throws IOException {
        BufferedImage source;
        try {
            source = ImageIO.read(new ByteArrayInputStream(file));
        } catch (IOException | RuntimeException e) {
            // A damaged file; the message of the decoder is technical and always English.
            throw new IOException(I18n.t("tryon.unreadable"), e);
        }
        if (source == null) throw new IOException(I18n.t("tryon.unreadable"));
        // Shrinking a large photo in steps keeps its details.
        while (Math.min(source.getWidth(), source.getHeight()) > 2 * HEIGHT) source = half(source);
        return source;
    }

    /** Fits a picture into the middle of a new photo of the given size. */
    private static byte[] draw(BufferedImage source, int quarterTurns, int newWidth, int newHeight) throws IOException {
        boolean lying = quarterTurns % 2 != 0;
        double width = lying ? source.getHeight() : source.getWidth();
        double height = lying ? source.getWidth() : source.getHeight();
        double scale = Math.min(newWidth / width, newHeight / height);

        BufferedImage photo = new BufferedImage(newWidth, newHeight, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = photo.createGraphics();
        g.setColor(new Color(0xF0F0F0));
        g.fillRect(0, 0, newWidth, newHeight);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.translate(newWidth / 2.0, newHeight / 2.0);
        g.rotate(Math.PI / 2 * quarterTurns);
        g.scale(scale, scale);
        g.drawImage(source, -source.getWidth() / 2, -source.getHeight() / 2, null);
        g.dispose();
        return write(photo, "jpg");
    }

    private static BufferedImage half(BufferedImage source) {
        BufferedImage half = new BufferedImage(source.getWidth() / 2, source.getHeight() / 2, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = half.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(source, 0, 0, half.getWidth(), half.getHeight(), null);
        g.dispose();
        return half;
    }

    /** Turns a picture of the screen into a PNG file. */
    public static byte[] png(Image image) throws IOException {
        int width = (int) image.getWidth(), height = (int) image.getHeight();
        BufferedImage copy = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        PixelReader pixels = image.getPixelReader();
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) copy.setRGB(x, y, pixels.getArgb(x, y));
        }
        return write(copy, "png");
    }

    private static byte[] write(BufferedImage image, String format) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, format, out);
        return out.toByteArray();
    }
}
