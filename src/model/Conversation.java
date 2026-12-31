package model;

import java.time.LocalDateTime;

/**
 * One line of the message list: the other person and the latest message.
 */
public class Conversation {

    private final int userId;
    private final String name;
    private final boolean seller;
    private final String lastText;
    private final boolean lastMine;
    private final LocalDateTime lastAt;
    private final int unread;

    /**
     * @param userId   the other person
     * @param seller   true if the other person has a seller profile
     * @param lastMine true if the current user wrote the latest message
     * @param unread   number of messages the current user has not read
     */
    public Conversation(int userId, String name, boolean seller, String lastText, boolean lastMine,
                        LocalDateTime lastAt, int unread) {
        this.userId = userId;
        this.name = name;
        this.seller = seller;
        this.lastText = lastText;
        this.lastMine = lastMine;
        this.lastAt = lastAt;
        this.unread = unread;
    }

    public int getUserId() { return userId; }

    public String getName() { return name; }

    public boolean isSeller() { return seller; }

    public String getLastText() { return lastText; }

    public boolean isLastMine() { return lastMine; }

    public LocalDateTime getLastAt() { return lastAt; }

    public int getUnread() { return unread; }
}
