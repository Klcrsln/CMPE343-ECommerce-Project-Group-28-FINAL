package controller;

import dao.SocialGameDAO;
import dao.StoryDAO;
import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import model.Conversation;
import model.Message;
import model.Role;
import model.User;
import ui.Avatar;
import ui.Navigator;
import ui.Page;
import ui.StoryRow;
import ui.Ui;
import util.FuzzySearch;
import util.I18n;
import util.UndoManager;

import java.util.List;

/**
 * Stories of the sellers and conversations between customers and sellers.
 */
public class MessagesController implements Page {

    @FXML private StackPane ownAvatar;
    @FXML private Label ownName;
    @FXML private TextField searchField;
    @FXML private HBox storyRow;
    @FXML private ListView<Conversation> contacts;
    @FXML private VBox emptyBox;
    @FXML private VBox chatBox;
    @FXML private StackPane contactAvatar;
    @FXML private Label contactLabel;
    @FXML private Hyperlink profileLink;
    @FXML private ScrollPane chatScroll;
    @FXML private VBox chat;
    @FXML private TextField messageField;

    private final SocialGameDAO dao = new SocialGameDAO();
    private final User user = Navigator.getCurrentUser();
    private List<Conversation> conversations = List.of();
    /** Messages of the open conversation. */
    private List<Message> messages = List.of();
    /** Person of the open conversation, or null. */
    private Conversation open;
    /** True while the list is filled again, so that the selection does not open anything. */
    private boolean filling;
    /** Product of the latest question, so that an answer also appears on its page. */
    private Integer lastProductId;

    @FXML
    public void initialize() {
        // Sellers reach their own profile through their picture.
        if (user.getRole() == Role.SELLER) {
            ownAvatar.getStyleClass().add("clickable");
            ownAvatar.setOnMouseClicked(e -> SellerProfileController.open(user.getUserId()));
        }
        emptyBox.getChildren().add(0, Ui.drawing("messages"));
        contacts.setCellFactory(view -> new ContactCell());
        contacts.setPlaceholder(Ui.label(I18n.t("messages.empty"), "muted"));
        contacts.getSelectionModel().selectedItemProperty().addListener((obs, old, now) -> {
            if (!filling && now != null) openChat(now);
        });
        searchField.textProperty().addListener(o -> showContacts());
    }

    @Override
    public void refresh() throws Exception {
        ownAvatar.getChildren().setAll(Avatar.of(user.getUserId(), user.getFullName(), 36));
        ownName.setText(user.getFullName());
        StoryRow.fill(storyRow, new StoryDAO().listFollowed(user.getUserId()), user);

        if (open != null) dao.markConversationRead(user.getUserId(), open.getUserId());
        conversations = dao.listConversations(user.getUserId());
        // A conversation without messages closes, for example after it has been deleted.
        int openId = open == null ? 0 : open.getUserId();
        open = conversations.stream().filter(c -> c.getUserId() == openId).findFirst().orElse(null);
        showContacts();
        Ui.show(open == null, emptyBox);
        Ui.show(open != null, chatBox);
        if (open != null) showChat();
    }

    /** Lists the people whose name fits the search. */
    private void showContacts() {
        String search = FuzzySearch.fold(searchField.getText());
        filling = true;
        contacts.getItems().clear();
        for (Conversation contact : conversations) {
            if (!FuzzySearch.fold(contact.getName()).contains(search)) continue;
            contacts.getItems().add(contact);
            if (open != null && contact.getUserId() == open.getUserId()) contacts.getSelectionModel().select(contact);
        }
        filling = false;
    }

    private void openChat(Conversation contact) {
        if (open == null || open.getUserId() != contact.getUserId()) messageField.clear();
        open = contact;
        // The list must not change while it still handles the click.
        Platform.runLater(() -> {
            Ui.attempt(this::refresh);
            Navigator.updateCounters();
        });
    }

    private void showChat() throws Exception {
        contactAvatar.getChildren().setAll(Avatar.of(open.getUserId(), open.getName(), 40));
        contactLabel.setText(open.getName());
        Ui.show(open.isSeller(), profileLink);
        chat.getChildren().clear();
        lastProductId = null;
        messages = dao.listConversation(user.getUserId(), open.getUserId());
        for (Message message : messages) {
            // The product is named once, where the conversation turns to it.
            if (message.getProductId() != null && !message.getProductId().equals(lastProductId)) {
                chat.getChildren().add(Ui.label(I18n.t("messages.about", message.getProductName()), "field-label"));
                lastProductId = message.getProductId();
            }
            HBox line = bubble(message);
            if (message.getSenderId() == user.getUserId()) {
                Hyperlink takeBack = new Hyperlink(I18n.t("messages.takeback"));
                takeBack.setMinWidth(Hyperlink.USE_PREF_SIZE);
                takeBack.setOnAction(e -> takeBack(message));
                line.getChildren().add(0, takeBack);
            }
            chat.getChildren().add(line);
        }
        // The new messages need their place before the list can move to the last one.
        Platform.runLater(() -> {
            chatScroll.applyCss();
            chatScroll.layout();
            chatScroll.setVvalue(1);
        });
    }

    /** Draws one message; the user's own messages stand on the right. */
    static HBox bubble(Message message) {
        boolean mine = message.getSenderId() == Navigator.getCurrentUser().getUserId();
        Label text = Ui.label(message.getContent(), "bubble", mine ? "bubble-mine" : "bubble-theirs");
        VBox bubble = new VBox(3, text, Ui.label(Ui.date(message.getCreatedAt()), "muted"));
        bubble.setAlignment(mine ? Pos.CENTER_RIGHT : Pos.CENTER_LEFT);
        bubble.setMaxWidth(380);
        HBox line = new HBox(10, bubble);
        line.setAlignment(bubble.getAlignment());
        return line;
    }

    /** Takes one of the user's messages back. */
    private void takeBack(Message message) {
        Ui.attempt(() -> {
            boolean hidden = dao.isHiddenByReceiver(message.getMessageId());
            UndoManager.require(dao.deleteMessage(user.getUserId(), message.getMessageId()));
            UndoManager.record(user, "MESSAGE_TAKE_BACK", I18n.t("done.takeback"), () -> dao.restoreMessage(message, hidden));
        });
    }

    /** Deletes the open conversation for the user; the other person keeps the messages. */
    @FXML
    public void deleteChat() {
        int other = open.getUserId();
        int first = messages.stream().mapToInt(Message::getMessageId).min().orElse(0);
        int last = messages.stream().mapToInt(Message::getMessageId).max().orElse(0);
        String name = open.getName();
        Ui.attempt(() -> {
            UndoManager.require(dao.setHidden(user.getUserId(), other, first, last, true));
            UndoManager.record(user, "CHAT_DELETE", I18n.t("done.chat.delete", name),
                    () -> UndoManager.require(dao.setHidden(user.getUserId(), other, first, last, false)));
        });
    }

    @FXML
    public void openProfile() {
        SellerProfileController.open(open.getUserId());
    }

    @FXML
    public void send() {
        String text = messageField.getText().trim();
        if (open == null || text.isEmpty()) return;
        int receiver = open.getUserId();
        Ui.attempt(() -> {
            int id = dao.sendMessage(user.getUserId(), receiver, lastProductId, text);
            messageField.clear();
            UndoManager.record(user, "MESSAGE_SEND", I18n.t("done.message"),
                    () -> UndoManager.require(dao.deleteMessage(user.getUserId(), id)));
        });
    }

    /** Row with the name, the beginning of the latest message and its age. */
    private static class ContactCell extends ListCell<Conversation> {

        private ContactCell() {
            // Long messages are cut off instead of making the list wider.
            setPrefWidth(0);
        }

        @Override
        protected void updateItem(Conversation contact, boolean empty) {
            super.updateItem(contact, empty);
            if (empty || contact == null) {
                setGraphic(null);
                return;
            }
            boolean unread = contact.getUnread() > 0;
            String start = contact.isLastMine() ? I18n.t("messages.you") + " " : "";
            Label text = Ui.label(start + contact.getLastText().replace('\n', ' '), unread ? "strong" : "muted");
            text.setWrapText(false);
            text.setMinWidth(0);
            Label age = Ui.label(" · " + Ui.ago(contact.getLastAt()), "muted");
            age.setMinWidth(Label.USE_PREF_SIZE);
            Label name = Ui.label(contact.getName(), "contact-name");
            VBox texts = new VBox(2, name, new HBox(text, age));
            texts.setMinWidth(0);
            texts.setAlignment(Pos.CENTER_LEFT);
            HBox.setHgrow(texts, Priority.ALWAYS);
            HBox row = new HBox(12, Avatar.of(contact.getUserId(), contact.getName(), 46), texts);
            row.setAlignment(Pos.CENTER_LEFT);
            if (unread) {
                Label count = Ui.label(String.valueOf(contact.getUnread()), "unread");
                count.setMinWidth(Label.USE_PREF_SIZE);
                row.getChildren().add(count);
            }
            setGraphic(row);
        }
    }
}
