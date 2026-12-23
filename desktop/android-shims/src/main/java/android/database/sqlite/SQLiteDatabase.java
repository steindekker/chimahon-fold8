package android.database.sqlite;

import android.database.Cursor;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

/**
 * Desktop Android runtime leaf: JDBC-backed SQLiteDatabase surface using the
 * bundled sqlite-jdbc driver so read-only SQLite consumers (such as hoshi-card's
 * enrichment pack and JRP accent table) run identically on desktop.
 */
public class SQLiteDatabase implements java.io.Closeable {
    public static final int OPEN_READWRITE = 0x00000000;
    public static final int OPEN_READONLY = 0x00000001;
    public static final int NO_LOCALIZED_COLLATORS = 0x00000010;
    public static final int CREATE_IF_NECESSARY = 0x10000000;

    public interface CursorFactory { }

    static {
        try {
            Class.forName("org.sqlite.JDBC");
        } catch (ClassNotFoundException ignored) {
        }
    }

    private final Object lock = new Object();
    private final String path;
    private final Connection connection;
    private volatile boolean open = true;

    private SQLiteDatabase(String path, Connection connection) {
        this.path = path;
        this.connection = connection;
    }

    public static SQLiteDatabase openDatabase(String path, CursorFactory factory, int flags) {
        if (path == null || path.isEmpty()) {
            throw new SQLiteException("Database path is empty");
        }
        boolean readOnly = (flags & OPEN_READONLY) != 0;
        if (readOnly && !":memory:".equals(path)) {
            File f = new File(path);
            if (!f.isFile()) {
                throw new SQLiteException("Cannot open read-only database: " + path);
            }
        }
        Properties props = new Properties();
        if (readOnly) {
            // SQLITE_OPEN_READONLY = 1
            props.setProperty("open_mode", "1");
        }
        try {
            Connection conn = DriverManager.getConnection("jdbc:sqlite:" + path, props);
            return new SQLiteDatabase(path, conn);
        } catch (SQLException e) {
            throw new SQLiteException("Failed to open SQLite database: " + path, e);
        }
    }

    public Cursor rawQuery(String sql, String[] selectionArgs) {
        synchronized (lock) {
            if (!open) {
                throw new SQLiteException("Database is closed: " + path);
            }
            try (PreparedStatement stmt = connection.prepareStatement(sql)) {
                if (selectionArgs != null) {
                    for (int i = 0; i < selectionArgs.length; i++) {
                        stmt.setString(i + 1, selectionArgs[i]);
                    }
                }
                try (ResultSet rs = stmt.executeQuery()) {
                    ResultSetMetaData meta = rs.getMetaData();
                    int colCount = meta.getColumnCount();
                    String[] colNames = new String[colCount];
                    for (int i = 0; i < colCount; i++) {
                        colNames[i] = meta.getColumnLabel(i + 1);
                    }
                    List<Object[]> rows = new ArrayList<>();
                    while (rs.next()) {
                        Object[] row = new Object[colCount];
                        for (int i = 0; i < colCount; i++) {
                            row[i] = rs.getObject(i + 1);
                        }
                        rows.add(row);
                    }
                    return new ListCursor(colNames, rows);
                }
            } catch (SQLException e) {
                throw new SQLiteException("rawQuery failed: " + sql, e);
            }
        }
    }

    public String getPath() { return path; }
    public boolean isOpen() { return open; }

    @Override
    public void close() {
        synchronized (lock) {
            open = false;
            try {
                connection.close();
            } catch (SQLException ignored) {
            }
        }
    }

    private static final class ListCursor implements Cursor {
        private final String[] columnNames;
        private final List<Object[]> rows;
        private int position = -1;
        private boolean closed = false;

        ListCursor(String[] columnNames, List<Object[]> rows) {
            this.columnNames = columnNames;
            this.rows = rows;
        }

        private Object valueAt(int columnIndex) {
            if (position < 0 || position >= rows.size()) {
                throw new IndexOutOfBoundsException("Cursor position out of bounds: " + position);
            }
            return rows.get(position)[columnIndex];
        }

        @Override public int getCount() { return rows.size(); }
        @Override public int getPosition() { return position; }

        @Override
        public boolean move(int offset) {
            return moveToPosition(position + offset);
        }

        @Override
        public boolean moveToPosition(int pos) {
            if (pos >= rows.size()) {
                position = rows.size();
                return false;
            }
            if (pos < 0) {
                position = -1;
                return false;
            }
            position = pos;
            return true;
        }

        @Override public boolean moveToFirst() { return moveToPosition(0); }
        @Override public boolean moveToLast() { return moveToPosition(rows.size() - 1); }
        @Override public boolean moveToNext() { return moveToPosition(position + 1); }
        @Override public boolean moveToPrevious() { return moveToPosition(position - 1); }
        @Override public boolean isFirst() { return position == 0 && !rows.isEmpty(); }
        @Override public boolean isLast() { return !rows.isEmpty() && position == rows.size() - 1; }
        @Override public boolean isBeforeFirst() { return rows.isEmpty() || position == -1; }
        @Override public boolean isAfterLast() { return rows.isEmpty() || position == rows.size(); }

        @Override
        public int getColumnIndex(String columnName) {
            if (columnName == null) return -1;
            for (int i = 0; i < columnNames.length; i++) {
                if (columnName.equalsIgnoreCase(columnNames[i])) return i;
            }
            return -1;
        }

        @Override
        public int getColumnIndexOrThrow(String columnName) {
            int idx = getColumnIndex(columnName);
            if (idx < 0) throw new IllegalArgumentException("Column not found: " + columnName);
            return idx;
        }

        @Override public String getColumnName(int columnIndex) { return columnNames[columnIndex]; }
        @Override public String[] getColumnNames() { return columnNames.clone(); }
        @Override public int getColumnCount() { return columnNames.length; }

        @Override
        public byte[] getBlob(int columnIndex) {
            Object v = valueAt(columnIndex);
            if (v == null) return null;
            if (v instanceof byte[]) return (byte[]) v;
            if (v instanceof String) return ((String) v).getBytes(StandardCharsets.UTF_8);
            return String.valueOf(v).getBytes(StandardCharsets.UTF_8);
        }

        @Override
        public String getString(int columnIndex) {
            Object v = valueAt(columnIndex);
            if (v == null) return null;
            if (v instanceof byte[]) return new String((byte[]) v, StandardCharsets.UTF_8);
            return String.valueOf(v);
        }

        @Override
        public short getShort(int columnIndex) {
            Object v = valueAt(columnIndex);
            if (v == null) return 0;
            if (v instanceof Number) return ((Number) v).shortValue();
            return Short.parseShort(String.valueOf(v));
        }

        @Override
        public int getInt(int columnIndex) {
            Object v = valueAt(columnIndex);
            if (v == null) return 0;
            if (v instanceof Number) return ((Number) v).intValue();
            return Integer.parseInt(String.valueOf(v));
        }

        @Override
        public long getLong(int columnIndex) {
            Object v = valueAt(columnIndex);
            if (v == null) return 0L;
            if (v instanceof Number) return ((Number) v).longValue();
            return Long.parseLong(String.valueOf(v));
        }

        @Override
        public float getFloat(int columnIndex) {
            Object v = valueAt(columnIndex);
            if (v == null) return 0f;
            if (v instanceof Number) return ((Number) v).floatValue();
            return Float.parseFloat(String.valueOf(v));
        }

        @Override
        public double getDouble(int columnIndex) {
            Object v = valueAt(columnIndex);
            if (v == null) return 0.0;
            if (v instanceof Number) return ((Number) v).doubleValue();
            return Double.parseDouble(String.valueOf(v));
        }

        @Override
        public int getType(int columnIndex) {
            Object v = valueAt(columnIndex);
            if (v == null) return FIELD_TYPE_NULL;
            if (v instanceof byte[]) return FIELD_TYPE_BLOB;
            if (v instanceof Float || v instanceof Double) return FIELD_TYPE_FLOAT;
            if (v instanceof Number) return FIELD_TYPE_INTEGER;
            return FIELD_TYPE_STRING;
        }

        @Override public boolean isNull(int columnIndex) { return valueAt(columnIndex) == null; }
        @Override public void close() { closed = true; }
        @Override public boolean isClosed() { return closed; }
    }
}
