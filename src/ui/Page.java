package ui;

/**
 * A screen shown inside the main window. After every action and every undo
 * the visible page is asked to read its data again.
 */
public interface Page {

    /**
     * Reads data from the database and updates the controls.
     *
     * @throws Exception if the data cannot be read; the message is shown to the user
     */
    void refresh() throws Exception;
}
