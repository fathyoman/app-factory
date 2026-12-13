package android.content.res;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;
/** Desktop stand-in: assets are handed in as bytes, so extraction can be tested without an APK. */
public class AssetManager {
    public final Map<String, byte[]> files = new HashMap<String, byte[]>();
    public InputStream open(String name) throws IOException {
        byte[] b = files.get(name);
        if (b == null) { throw new IOException("asset not found: " + name); }
        return new ByteArrayInputStream(b);
    }
}
