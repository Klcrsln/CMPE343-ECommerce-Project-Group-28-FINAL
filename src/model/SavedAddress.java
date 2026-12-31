package model;

/**
 * Saved delivery address belonging to a user (e.g. Home, Work).
 */
public class SavedAddress {

    private final int addressId;
    private final int userId;
    private final String label;
    private final String fullAddress;

    /** Creates a saved address entry. */
    public SavedAddress(int addressId, int userId, String label, String fullAddress) {
        this.addressId = addressId;
        this.userId = userId;
        this.label = label;
        this.fullAddress = fullAddress;
    }

    public int getAddressId() { return addressId; }
    public int getUserId() { return userId; }
    public String getLabel() { return label; }
    public String getFullAddress() { return fullAddress; }

    @Override
    public String toString() {
        return label + " — " + fullAddress;
    }
}
