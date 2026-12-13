package android.app;
import android.content.Context;
import android.content.res.AssetManager;
import java.io.File;
public class Activity extends Context {
    public File filesDir;
    public AssetManager assets = new AssetManager();
    public Application application = new Application();
    public Object audio = null;
    public File getFilesDir() { return filesDir; }
    public AssetManager getAssets() { return assets; }
    public Application getApplication() { return application; }
    public Object getSystemService(String name) { return audio; }
}
