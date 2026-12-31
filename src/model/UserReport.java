package model;

import java.time.LocalDateTime;

/**
 * Customer moderation report against a user or seller, reviewed by Administrators.
 */
public class UserReport {
    private final int reportId;
    private final int reporterId;
    private final String reporterUsername;
    private final int reportedUserId;
    private final String reportedUsername;
    private final boolean reportedBanned;
    private final String reason;
    private final String details;
    private final String status;
    private final LocalDateTime createdAt;

    public UserReport(int reportId, int reporterId, String reporterUsername,
                      int reportedUserId, String reportedUsername, boolean reportedBanned,
                      String reason, String details, String status, LocalDateTime createdAt) {
        this.reportId = reportId;
        this.reporterId = reporterId;
        this.reporterUsername = reporterUsername;
        this.reportedUserId = reportedUserId;
        this.reportedUsername = reportedUsername;
        this.reportedBanned = reportedBanned;
        this.reason = reason;
        this.details = details;
        this.status = status;
        this.createdAt = createdAt;
    }

    public int getReportId() { return reportId; }
    public int getReporterId() { return reporterId; }
    public String getReporterUsername() { return reporterUsername; }
    public int getReportedUserId() { return reportedUserId; }
    public String getReportedUsername() { return reportedUsername; }
    public boolean isReportedBanned() { return reportedBanned; }
    public String getReason() { return reason; }
    public String getDetails() { return details; }
    public String getStatus() { return status; }
    public LocalDateTime getCreatedAt() { return createdAt; }
}
