package ui;

import dao.ProfilePhotoDAO;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.image.Image;
import javafx.scene.layout.Region;
import javafx.scene.paint.ImagePattern;
import javafx.scene.shape.Circle;

import java.io.ByteArrayInputStream;
import java.util.HashMap;
import java.util.Map;

/**
 * Round picture of a person: the profile photo, or the initials if there is none.
 */
public final class Avatar {

    /** Photos read since the page was opened; null means that the user has none. */
    private static final Map<Integer, byte[]> PHOTOS = new HashMap<>();

    private Avatar() {
    }

    /** Forgets the photos, so that changed ones are read again. */
    public static void clear() {
        PHOTOS.clear();
    }

    /** Creates the picture of a user with the given diameter. */
    public static Node of(int userId, String fullName, double size) {
        if (!PHOTOS.containsKey(userId)) Ui.attempt(() -> PHOTOS.put(userId, new ProfilePhotoDAO().find(userId)));
        byte[] photo = PHOTOS.get(userId);
        if (photo != null) {
            // Twice the size keeps the photo sharp on screens with a high resolution.
            Image image = new Image(new ByteArrayInputStream(photo), size * 2, size * 2, true, true);
            return new Circle(size / 2, new ImagePattern(image));
        }
        String[] names = fullName.split(" ");
        String last = names.length > 1 ? names[names.length - 1].substring(0, 1) : "";
        Label initials = Ui.label(names[0].substring(0, 1) + last, "avatar");
        initials.setMinSize(size, size);
        initials.setPrefSize(size, size);
        initials.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        initials.setStyle("-fx-font-size: " + Math.round(size * 0.36) + "px;");
        return initials;
    }
}
