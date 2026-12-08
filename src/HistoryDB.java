import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Stores chat history and user records. Database operations share one synchronized JDBC connection. */
public class HistoryDB implements AutoCloseable {
    public static final String DEFAULT_FILE_NAME = "History.db";
    public static final String LEGACY_FILE_NAME = "History.txt";

    private static final String LEGACY_FORMAT = "yyyy-MM-dd HH:mm:ss";
    private static final String META_LEGACY_IMPORTED = "legacy_history_txt_imported";

    private final File file;
    private Connection connection;

    /** One stored message together with the user IDs it was delivered to. */
    public record StoredMessage(Message message, List<Integer> receiverIds) {
    }

    /** Last known state of a user ID, used to label historical receivers after a restart. */
    public record UserRecord(int userId, String userName, Date logoutTime) {
    }

    public HistoryDB(File file) {
        this.file = file.getAbsoluteFile();
    }

    public File getFile() {
        return file;
    }

    public synchronized void open() throws SQLException {
        if (connection != null) {
            return;
        }
        try {
            Class.forName("org.sqlite.JDBC");
        } catch (ClassNotFoundException e) {
            throw new SQLException(
                    "SQLite JDBC driver not found; add lib/sqlite-jdbc-*.jar to the class path", e);
        }
        File parent = file.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            throw new SQLException("cannot create directory " + parent.getPath());
        }
        connection = DriverManager.getConnection("jdbc:sqlite:" + file.getPath());
        try (Statement st = connection.createStatement()) {
            st.execute("PRAGMA foreign_keys = ON");
            st.execute("PRAGMA busy_timeout = 5000");
            st.execute("PRAGMA synchronous = NORMAL");
            st.executeUpdate("CREATE TABLE IF NOT EXISTS messages ("
                    + "msg_id INTEGER PRIMARY KEY AUTOINCREMENT,"
                    + "content TEXT NOT NULL,"
                    + "sender TEXT NOT NULL,"
                    + "sender_id INTEGER NOT NULL,"
                    + "send_time INTEGER NOT NULL)");
            st.executeUpdate("CREATE INDEX IF NOT EXISTS idx_messages_sender ON messages(sender)");
            st.executeUpdate(
                    "CREATE INDEX IF NOT EXISTS idx_messages_send_time ON messages(send_time)");
            st.executeUpdate("CREATE TABLE IF NOT EXISTS receivers ("
                    + "msg_id INTEGER NOT NULL REFERENCES messages(msg_id) ON DELETE CASCADE,"
                    + "receiver_id INTEGER NOT NULL,"
                    + "PRIMARY KEY (msg_id, receiver_id))");
            st.executeUpdate(
                    "CREATE INDEX IF NOT EXISTS idx_receivers_receiver ON receivers(receiver_id)");
            st.executeUpdate("CREATE TABLE IF NOT EXISTS users ("
                    + "user_id INTEGER PRIMARY KEY,"
                    + "user_name TEXT NOT NULL,"
                    + "first_seen INTEGER NOT NULL,"
                    + "logout_time INTEGER)");
            st.executeUpdate("CREATE TABLE IF NOT EXISTS schema_meta ("
                    + "meta_key TEXT PRIMARY KEY,"
                    + "meta_value TEXT NOT NULL)");
        }
    }

    /**
     * Imports the old {@code content$sender$id$yyyy-MM-dd HH:mm:ss} lines exactly once.
     *
     * @return the number of imported messages; 0 when the file is absent or already imported
     */
    public synchronized int importLegacyTxt(File txtFile) throws IOException, SQLException {
        requireOpen();
        if (txtFile == null || !txtFile.isFile() || hasMeta(META_LEGACY_IMPORTED)) {
            return 0;
        }
        SimpleDateFormat format = new SimpleDateFormat(LEGACY_FORMAT);
        format.setLenient(false);
        int imported = 0;
        boolean autoCommit = connection.getAutoCommit();
        connection.setAutoCommit(false);
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(new FileInputStream(txtFile), StandardCharsets.UTF_8));
             PreparedStatement insertMessage = connection.prepareStatement(
                     "INSERT INTO messages(content, sender, sender_id, send_time) VALUES(?,?,?,?)");
             PreparedStatement insertUser = connection.prepareStatement(
                     "INSERT INTO users(user_id, user_name, first_seen, logout_time) VALUES(?,?,?,NULL)"
                             + " ON CONFLICT(user_id) DO NOTHING")) {
            String line;
            while ((line = reader.readLine()) != null) {
                String[] parts = line.split("\\$");
                if (parts.length != 4) {
                    continue;
                }
                int senderId;
                long sendTime;
                try {
                    senderId = Integer.parseInt(parts[2]);
                    sendTime = format.parse(parts[3]).getTime();
                } catch (NumberFormatException | ParseException e) {
                    continue;
                }
                insertMessage.setString(1, parts[0]);
                insertMessage.setString(2, parts[1]);
                insertMessage.setInt(3, senderId);
                insertMessage.setLong(4, sendTime);
                insertMessage.executeUpdate();
                if (senderId != 0) {
                    insertUser.setInt(1, senderId);
                    insertUser.setString(2, parts[1]);
                    insertUser.setLong(3, sendTime);
                    insertUser.executeUpdate();
                }
                imported++;
            }
            setMeta(META_LEGACY_IMPORTED, "1");
            connection.commit();
        } catch (IOException | SQLException e) {
            connection.rollback();
            throw e;
        } finally {
            connection.setAutoCommit(autoCommit);
        }
        return imported;
    }

    /** Loads the whole history in insertion order. */
    public synchronized List<StoredMessage> loadAll() throws SQLException {
        requireOpen();
        Map<Long, List<Integer>> receiversByMessage = new HashMap<>();
        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery(
                     "SELECT msg_id, receiver_id FROM receivers ORDER BY msg_id, receiver_id")) {
            while (rs.next()) {
                receiversByMessage
                        .computeIfAbsent(rs.getLong("msg_id"), key -> new ArrayList<>())
                        .add(rs.getInt("receiver_id"));
            }
        }
        List<StoredMessage> messages = new ArrayList<>();
        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery("SELECT msg_id, content, sender, sender_id, send_time"
                     + " FROM messages ORDER BY msg_id")) {
            while (rs.next()) {
                long msgId = rs.getLong("msg_id");
                Message message = new Message(
                        rs.getString("content"), rs.getString("sender"), rs.getInt("sender_id"));
                message.sendTime = new Date(rs.getLong("send_time"));
                message.msgId = msgId;
                // History is replayed to clients between START_DELIVERY and END_DELIVERY.
                message.type = MessageType.DELIVERY;
                messages.add(new StoredMessage(
                        message, receiversByMessage.getOrDefault(msgId, List.of())));
            }
        }
        return messages;
    }

    /** Stores one broadcast message and returns its database ID (used for receivers). */
    public synchronized long append(Message message) throws SQLException {
        requireOpen();
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO messages(content, sender, sender_id, send_time) VALUES(?,?,?,?)",
                Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, message.content == null ? "" : message.content);
            ps.setString(2, message.sender == null ? "" : message.sender);
            ps.setInt(3, message.id);
            ps.setLong(4, message.sendTime == null
                    ? System.currentTimeMillis() : message.sendTime.getTime());
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) {
                    return keys.getLong(1);
                }
            }
        }
        throw new SQLException("SQLite did not return a message ID");
    }

    /** Stores which users a message was successfully written to. */
    public synchronized void addReceivers(long msgId, Collection<Integer> receiverIds)
            throws SQLException {
        requireOpen();
        if (receiverIds == null || receiverIds.isEmpty()) {
            return;
        }
        boolean autoCommit = connection.getAutoCommit();
        connection.setAutoCommit(false);
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT OR IGNORE INTO receivers(msg_id, receiver_id) VALUES(?,?)")) {
            for (Integer receiverId : receiverIds) {
                ps.setLong(1, msgId);
                ps.setInt(2, receiverId);
                ps.addBatch();
            }
            ps.executeBatch();
            connection.commit();
        } catch (SQLException e) {
            connection.rollback();
            throw e;
        } finally {
            connection.setAutoCommit(autoCommit);
        }
    }

    /** Remembers the name a user logged in with and clears a previous logout time. */
    public synchronized void recordLogin(int userId, String userName) throws SQLException {
        requireOpen();
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO users(user_id, user_name, first_seen, logout_time) VALUES(?,?,?,NULL)"
                        + " ON CONFLICT(user_id) DO UPDATE SET"
                        + " user_name=excluded.user_name, logout_time=NULL")) {
            ps.setInt(1, userId);
            ps.setString(2, userName == null ? "" : userName);
            ps.setLong(3, System.currentTimeMillis());
            ps.executeUpdate();
        }
    }

    /** Records when a user disconnected; the stored name is kept. */
    public synchronized void recordLogout(int userId, Date time) throws SQLException {
        requireOpen();
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO users(user_id, user_name, first_seen, logout_time) VALUES(?,'',?,?)"
                        + " ON CONFLICT(user_id) DO UPDATE SET logout_time=excluded.logout_time")) {
            long now = System.currentTimeMillis();
            ps.setInt(1, userId);
            ps.setLong(2, now);
            ps.setLong(3, time == null ? now : time.getTime());
            ps.executeUpdate();
        }
    }

    /** Loads all known users so historical receivers can be labelled after a restart. */
    public synchronized List<UserRecord> loadUsers() throws SQLException {
        requireOpen();
        List<UserRecord> users = new ArrayList<>();
        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery(
                     "SELECT user_id, user_name, logout_time FROM users ORDER BY user_id")) {
            while (rs.next()) {
                users.add(readUser(rs));
            }
        }
        return users;
    }

    /** Looks up one user number, used to log in again with a remembered number. */
    public synchronized UserRecord findUser(int userId) throws SQLException {
        requireOpen();
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT user_id, user_name, logout_time FROM users WHERE user_id = ?")) {
            ps.setInt(1, userId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? readUser(rs) : null;
            }
        }
    }

    private static UserRecord readUser(ResultSet rs) throws SQLException {
        long logoutMillis = rs.getLong("logout_time");
        Date logoutTime = rs.wasNull() ? null : new Date(logoutMillis);
        return new UserRecord(rs.getInt("user_id"), rs.getString("user_name"), logoutTime);
    }

    @Override
    public synchronized void close() {
        if (connection == null) {
            return;
        }
        try {
            connection.close();
        } catch (SQLException ignored) {
            // Closing the last connection is best effort; the process is about to exit anyway.
        } finally {
            connection = null;
        }
    }

    private boolean hasMeta(String key) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT meta_value FROM schema_meta WHERE meta_key = ?")) {
            ps.setString(1, key);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    private void setMeta(String key, String value) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO schema_meta(meta_key, meta_value) VALUES(?,?)"
                        + " ON CONFLICT(meta_key) DO UPDATE SET meta_value=excluded.meta_value")) {
            ps.setString(1, key);
            ps.setString(2, value);
            ps.executeUpdate();
        }
    }

    private void requireOpen() throws SQLException {
        if (connection == null) {
            throw new SQLException("history database is not open");
        }
    }
}
