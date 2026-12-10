package android.database.sqlite;
import android.database.Cursor;
import java.sql.*;
/** The real Android class, replaced for the desktop harness by the same shape over JDBC. */
public class SQLiteDatabase {
  static { try { Class.forName("org.sqlite.JDBC"); } catch (Throwable ignored) {} }
  private final Connection conn;
  public SQLiteDatabase(String path) throws SQLException {
    conn = DriverManager.getConnection("jdbc:sqlite:" + path);
    try (Statement st = conn.createStatement()) { st.execute("PRAGMA busy_timeout=4000"); }
  }
  public Cursor rawQuery(final String sql, final String[] args) {
    try {
      final PreparedStatement ps = conn.prepareStatement(sql);
      if (args != null) { for (int i = 0; i < args.length; i++) ps.setString(i + 1, args[i]); }
      final ResultSet rs = ps.executeQuery();
      final ResultSetMetaData md = rs.getMetaData();
      final int n = md.getColumnCount();
      final String[] names = new String[n];
      for (int i = 0; i < n; i++) names[i] = md.getColumnLabel(i + 1);
      return new Cursor() {
        public boolean moveToNext() { try { return rs.next(); } catch (SQLException e) { return false; } }
        public boolean moveToFirst() { try { return rs.first(); } catch (SQLException e) { return false; } }
        public boolean moveToPosition(int p) { try { return rs.absolute(p + 1); } catch (SQLException e) { return false; } }
        public String getString(int i) { try { return rs.getString(i + 1); } catch (SQLException e) { return null; } }
        public int getInt(int i) { try { return rs.getInt(i + 1); } catch (SQLException e) { return 0; } }
        public long getLong(int i) { try { return rs.getLong(i + 1); } catch (SQLException e) { return 0L; } }
        public double getDouble(int i) { try { return rs.getDouble(i + 1); } catch (SQLException e) { return 0d; } }
        public boolean isNull(int i) { try { rs.getObject(i + 1); return rs.wasNull(); } catch (SQLException e) { return true; } }
        public int getColumnIndex(String name) { for (int i = 0; i < names.length; i++) if (names[i].equalsIgnoreCase(name)) return i; return -1; }
        public int getColumnIndexOrThrow(String name) { int i = getColumnIndex(name); if (i < 0) throw new IllegalArgumentException(name); return i; }
        public int getCount() { try { rs.last(); return rs.getRow(); } catch (SQLException e) { return 0; } }
        public int getColumnCount() { return n; }
        public String[] getColumnNames() { return names; }
        public void close() { try { rs.close(); ps.close(); } catch (SQLException ignored) {} }
      };
    } catch (SQLException e) { throw new RuntimeException(e); }
  }
  public void close() { try { conn.close(); } catch (SQLException ignored) {} }
}
