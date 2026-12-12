package rocks.spotifast.android;

import android.app.Activity;
import android.os.Bundle;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;

/** Android host for the future Rust playback library. */
public final class MainActivity extends Activity {
    private static native String nativeStatus();
    private static native String nativeConnect(String token, String name, String deviceId);
    private static native String nativePlayUri(String uri);
    static native String nativeResume();
    static native String nativePause();

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private TextView status;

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

        status = new TextView(this);
        boolean nativeAvailable = false;
        try {
            System.loadLibrary("spotifast_android_native");
            status.setText(nativeStatus());
            nativeAvailable = true;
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

        Button connect = button(root, "Sign in for playback", spacing);
        connect.setEnabled(nativeAvailable);
        connect.setOnClickListener(view -> {
            startForegroundService(new android.content.Intent(this, PlaybackService.class));
            status.setText("Opening Spotify sign-in...");
            OAuthFlow.authorize(this, (token, error) -> {
                if (error != null) {
                    stopService(new android.content.Intent(this, PlaybackService.class));
                    status.setText(error);
                    return;
                }
                status.setText("Connecting the built-in player...");
                String id = deviceId();
                worker.execute(() -> {
                    String result = nativeConnect(token, "Spotifast Android", id);
                    runOnUiThread(() -> {
                        if ("OK".equals(result)) {
                            android.content.Intent ready = new android.content.Intent(
                                    this, PlaybackService.class);
                            ready.setAction(PlaybackService.ACTION_CONNECTED);
                            startService(ready);
                            status.setText("Connected. Enter a Spotify URI to play.");
                        } else {
                            stopService(new android.content.Intent(this, PlaybackService.class));
                            status.setText(result);
                        }
                    });
                });
            });
        });

        EditText uri = new EditText(this);
        uri.setSingleLine(true);
        uri.setHint("spotify:track:...");
        root.addView(uri, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        Button play = button(root, "Play Spotify URI", spacing);
        play.setEnabled(nativeAvailable);
        play.setOnClickListener(view -> {
            String selectedUri = uri.getText().toString().trim();
            runNative(() -> nativePlayUri(selectedUri));
        });

        Button pause = button(root, "Pause", spacing);
        pause.setEnabled(nativeAvailable);
        pause.setOnClickListener(view -> runNative(MainActivity::nativePause));

        Button resume = button(root, "Resume", spacing);
        resume.setEnabled(nativeAvailable);
        resume.setOnClickListener(view -> runNative(MainActivity::nativeResume));

        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        setContentView(scroll);
    }

    private Button button(LinearLayout root, String label, int spacing) {
        Button button = new Button(this);
        button.setText(label);
        LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        layout.topMargin = spacing;
        root.addView(button, layout);
        return button;
    }

    private String deviceId() {
        String id = getPreferences(MODE_PRIVATE).getString("device_id", null);
        if (id == null) {
            id = UUID.randomUUID().toString().replace("-", "");
            getPreferences(MODE_PRIVATE).edit().putString("device_id", id).apply();
        }
        return id;
    }

    private void runNative(Supplier<String> command) {
        worker.execute(() -> {
            String result = command.get();
            runOnUiThread(() -> status.setText("OK".equals(result) ? "Command sent to Spotify Connect." : result));
        });
    }

    @Override
    protected void onDestroy() {
        worker.shutdown();
        super.onDestroy();
    }
}
