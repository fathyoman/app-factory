package android.database;
public interface Cursor extends java.io.Closeable {
  boolean moveToNext(); boolean moveToFirst(); boolean moveToPosition(int p);
  String getString(int i); int getInt(int i); long getLong(int i); double getDouble(int i);
  boolean isNull(int i); int getColumnIndex(String name); int getColumnIndexOrThrow(String name);
  int getCount(); int getColumnCount(); String[] getColumnNames(); void close();
}
