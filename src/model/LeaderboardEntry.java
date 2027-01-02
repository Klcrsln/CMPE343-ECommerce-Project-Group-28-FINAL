package model;

/**
 * Ranked entry in the Game Center leaderboard.
 */
public class LeaderboardEntry {
    private final int rank;
    private final int userId;
    private final String username;
    private final String fullName;
    private final int points;
    private final int wins;

    public LeaderboardEntry(int rank, int userId, String username, String fullName, int points, int wins) {
        this.rank = rank;
        this.userId = userId;
        this.username = username;
        this.fullName = fullName;
        this.points = points;
        this.wins = wins;
    }

    public int getRank() { return rank; }
    public int getUserId() { return userId; }
    public String getUsername() { return username; }
    public String getFullName() { return fullName; }
    public int getPoints() { return points; }
    public int getWins() { return wins; }
}
