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
    private static native String nativeDisconnect();

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private TextView status;
    private Button signOut;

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
            signOut.setEnabled(false);
            startForegroundService(new android.content.Intent(this, PlaybackService.class));
            status.setText("Opening Spotify sign-in...");
            OAuthFlow.authorize(this, (tokens, error) -> {
                if (error != null) {
                    stopService(new android.content.Intent(this, PlaybackService.class));
                    status.setText(error);
                    return;
                }
                connectTokens(tokens);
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
            runNative(() -> nativePlayUri(selectedUri), PlaybackService.ACTION_PLAYING);
        });

        Button pause = button(root, "Pause", spacing);
        pause.setEnabled(nativeAvailable);
        pause.setOnClickListener(view -> runNative(
                MainActivity::nativePause, PlaybackService.ACTION_PAUSED));

        Button resume = button(root, "Resume", spacing);
        resume.setEnabled(nativeAvailable);
        resume.setOnClickListener(view -> runNative(
                MainActivity::nativeResume, PlaybackService.ACTION_PLAYING));

        signOut = button(root, "Sign out", spacing);
        signOut.setEnabled(false);
        signOut.setOnClickListener(view -> worker.execute(() -> {
            nativeDisconnect();
            TokenStore.clear(this);
            runOnUiThread(() -> {
                stopService(new android.content.Intent(this, PlaybackService.class));
                signOut.setEnabled(false);
                status.setText("Signed out. Playback access was removed from this device.");
            });
        }));

        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        setContentView(scroll);
        if (nativeAvailable) {
            restoreSession();
        }
    }

    private void restoreSession() {
        worker.execute(() -> {
            String refreshToken = TokenStore.load(this);
            if (refreshToken == null) {
                return;
            }
            runOnUiThread(() -> {
                startForegroundService(new android.content.Intent(this, PlaybackService.class));
                status.setText("Restoring Spotify playback access...");
            });
            try {
                OAuthFlow.Tokens tokens = OAuthFlow.refresh(refreshToken);
                runOnUiThread(() -> connectTokens(tokens));
            } catch (Exception error) {
                TokenStore.clear(this);
                runOnUiThread(() -> {
                    stopService(new android.content.Intent(this, PlaybackService.class));
                    status.setText("Saved Spotify access expired. Sign in again.");
                });
            }
        });
    }

    private void connectTokens(OAuthFlow.Tokens tokens) {
        status.setText("Connecting the built-in player...");
        String id = deviceId();
        worker.execute(() -> {
            String result = nativeConnect(tokens.accessToken, "Spotifast Android", id);
            String message = result;
            if ("OK".equals(result)) {
                try {
                    TokenStore.save(this, tokens.refreshToken);
                    message = "Connected. Enter a Spotify URI to play.";
                } catch (Exception error) {
                    message = "Connected, but secure sign-in storage is unavailable.";
                }
            }
            String displayMessage = message;
            runOnUiThread(() -> {
                if ("OK".equals(result)) {
                    android.content.Intent ready = new android.content.Intent(
                            this, PlaybackService.class);
                    ready.setAction(PlaybackService.ACTION_CONNECTED);
                    startService(ready);
                    signOut.setEnabled(true);
                } else {
                    stopService(new android.content.Intent(this, PlaybackService.class));
                    signOut.setEnabled(false);
                }
                status.setText(displayMessage);
            });
        });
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

    private void runNative(Supplier<String> command, String playbackAction) {
        worker.execute(() -> {
            String result = command.get();
            runOnUiThread(() -> {
                if ("OK".equals(result)) {
                    android.content.Intent state = new android.content.Intent(
                            this, PlaybackService.class);
                    state.setAction(playbackAction);
                    startService(state);
                    status.setText("Command sent to Spotify Connect.");
                } else {
                    status.setText(result);
                }
            });
        });
    }

    @Override
    protected void onDestroy() {
        worker.shutdown();
        super.onDestroy();
    }
}
