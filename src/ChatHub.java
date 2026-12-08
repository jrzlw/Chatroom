import java.util.List;

/**
 * The browser-facing side of the chat server. {@link Server} implements this interface so
 * {@link WebServer} never depends on Swing or the TCP handler classes.
 */
public interface ChatHub {
    /** One online user, either connected through TCP or through the browser. */
    record OnlineUser(int id, String name) {
    }

    /** Outcome of trying to log in with a remembered 5 digit number. */
    record ClaimResult(Status status, String name) {
        public enum Status {
            CLAIMED, NOT_FOUND, ONLINE, ERROR
        }
    }

    /**
     * Parses the part after '#' in a login name, for example "12345".
     *
     * @return the user id, or null when the text is not exactly five digits in 10000..99999
     */
    static Integer parseUserId(String text) {
        if (text == null || text.length() != 5) {
            return null;
        }
        for (int i = 0; i < text.length(); i++) {
            if (!Character.isDigit(text.charAt(i))) {
                return null;
            }
        }
        int id = Integer.parseInt(text);
        return id >= 10000 && id <= 99999 ? id : null;
    }

    /** Broadcasts a message that was typed in the browser. */
    void broadcastFromWeb(String content, int senderId, String senderName) throws Exception;

    /** Broadcasts a server generated notice such as "enters..." or "exits...". */
    void broadcastSystem(String text) throws Exception;

    /** Returns the most recent messages, oldest first. */
    List<Message> recentMessages(int limit);

    /** Returns matching messages, newest first. Empty keyword means "any content". */
    List<Message> searchMessages(String keyword, String sender, int limit);

    /** Users currently connected through TCP. Browser sessions are added by WebServer. */
    List<OnlineUser> tcpOnlineUsers();

    /** Allocates a user ID for a browser login and remembers the nickname. */
    int allocateUserId(String name);

    /** Records the logout time of a browser user. */
    void recordUserLogout(int userId);

    /**
     * Logs in again with a stored user number. The returned status tells whether the number
     * belongs to a known user and whether it is free right now.
     */
    ClaimResult claimUserId(int userId);

    /** Releases a number after a browser session ends, so it can be reclaimed later. */
    void releaseUserId(int userId);
}
