package rocks.spotifast.android;

import android.app.Activity;
import android.os.Bundle;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Android host for the future Rust playback library. */
public final class MainActivity extends Activity {
    private static native String nativeStatus();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        int spacing = (int) (24 * getResources().getDisplayMetrics().density);
        root.setPadding(spacing, spacing, spacing, spacing);

        TextView title = new TextView(this);
        title.setText("Spotifast Android");
        title.setTextSize(28);
        title.setGravity(Gravity.CENTER);
        root.addView(title, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView status = new TextView(this);
        try {
            System.loadLibrary("spotifast_android_native");
            status.setText(nativeStatus());
        } catch (UnsatisfiedLinkError error) {
            status.setText("The Rust player library is not packaged. Playback is not available yet.");
        }
        status.setTextSize(16);
        status.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams statusLayout = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        statusLayout.topMargin = spacing;
        root.addView(status, statusLayout);

        setContentView(root);
    }
}
