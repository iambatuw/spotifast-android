package rocks.spotifast.android;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.IBinder;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Keeps the native player alive and exposes basic system media controls. */
public final class PlaybackService extends Service {
    public static final String ACTION_CONNECTED = "rocks.spotifast.android.CONNECTED";
    public static final String ACTION_PLAYING = "rocks.spotifast.android.PLAYING";
    public static final String ACTION_PAUSED = "rocks.spotifast.android.PAUSED";
    private static final String CHANNEL_ID = "spotifast_playback";
    private static final int NOTIFICATION_ID = 1;

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final AudioManager.OnAudioFocusChangeListener focusListener = change -> {
        if (change == AudioManager.AUDIOFOCUS_LOSS
                || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
            worker.execute(() -> {
                MainActivity.nativePause();
                setState(PlaybackState.STATE_PAUSED);
            });
        }
    };
    private MediaSession mediaSession;
    private AudioManager audioManager;
    private AudioFocusRequest focusRequest;
    private boolean connected;

    @Override
    public void onCreate() {
        super.onCreate();
        System.loadLibrary("spotifast_android_native");
        NotificationManager notifications = getSystemService(NotificationManager.class);
        notifications.createNotificationChannel(new NotificationChannel(
                CHANNEL_ID, "Spotifast playback", NotificationManager.IMPORTANCE_LOW));
        audioManager = getSystemService(AudioManager.class);
        focusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build())
                .setOnAudioFocusChangeListener(focusListener)
                .build();
        mediaSession = new MediaSession(this, "Spotifast Android");
        mediaSession.setCallback(new MediaSession.Callback() {
            @Override
            public void onPlay() {
                if (connected && audioManager.requestAudioFocus(focusRequest)
                        == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                    worker.execute(() -> {
                        if ("OK".equals(MainActivity.nativeResume())) {
                            setState(PlaybackState.STATE_PLAYING);
                        } else {
                            audioManager.abandonAudioFocusRequest(focusRequest);
                        }
                    });
                }
            }

            @Override
            public void onPause() {
                if (connected) {
                    worker.execute(() -> {
                        if ("OK".equals(MainActivity.nativePause())) {
                            setState(PlaybackState.STATE_PAUSED);
                        }
                        audioManager.abandonAudioFocusRequest(focusRequest);
                    });
                }
            }
        });
        mediaSession.setActive(true);
        setState(PlaybackState.STATE_PAUSED);
        showNotification();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_CONNECTED.equals(intent.getAction())) {
            connected = true;
            showNotification();
        } else if (intent != null && connected && ACTION_PLAYING.equals(intent.getAction())) {
            if (audioManager.requestAudioFocus(focusRequest)
                    == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                setState(PlaybackState.STATE_PLAYING);
            } else {
                worker.execute(MainActivity::nativePause);
                setState(PlaybackState.STATE_PAUSED);
            }
        } else if (intent != null && connected && ACTION_PAUSED.equals(intent.getAction())) {
            setState(PlaybackState.STATE_PAUSED);
            audioManager.abandonAudioFocusRequest(focusRequest);
        }
        return START_NOT_STICKY;
    }

    private void setState(int state) {
        mediaSession.setPlaybackState(new PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE)
                .setState(state, 0, 1)
                .build());
    }

    private void showNotification() {
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent launch = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification notification = new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle("Spotifast Android")
                .setContentText(connected ? "Spotify Connect is ready" : "Connecting to Spotify")
                .setContentIntent(launch)
                .setOngoing(true)
                .build();
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFICATION_ID, notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        audioManager.abandonAudioFocusRequest(focusRequest);
        mediaSession.release();
        worker.shutdown();
        super.onDestroy();
    }
}
