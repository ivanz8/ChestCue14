package com.example.chestcue14;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.media.AudioAttributes;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;

/**
 * Foreground service that repeats the cue vibration so it keeps running
 * with the screen off or the app in the background.
 * Timing values come from SharedPreferences "CueSettings"; changes made in MainActivity
 * apply live through a preference listener.
 */
public class CueService extends Service {

    public static final String ACTION_START = "com.example.chestcue14.START_CUE";
    public static final String ACTION_STOP = "com.example.chestcue14.STOP_CUE";
    // Lowest allowed settings in ms. Keep in step with android:min on the SeekBars in activity_main.xml.
    static final int MIN_DURATION = 10;
    static final int MIN_PAUSE = 100;
    /** Broadcast (package-only) sent whenever the running state changes, so the UI can sync its button. */
    public static final String ACTION_STATE_CHANGED = "com.example.chestcue14.CUE_STATE_CHANGED";

    private static final String CHANNEL_ID = "cue_channel";
    private static final int NOTIFICATION_ID = 1;
    private static final String PREFS_NAME = "CueSettings";
    private static final long REARM_MS = 10_000;

    /** True while the cue loop is running. Read by MainActivity to sync the button. */
    public static volatile boolean running = false;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private Vibrator vibrator;
    private PowerManager.WakeLock wakeLock;

    private VibrationEffect effect;
    private int duration, pause;
    private long rearmEvery, nextRearm;

    // Another vibration (a call, an alarm) can cancel a repeating pattern, so it is started again
    // about every 10 seconds, on an exact cycle boundary so the rhythm keeps its place.
    private final Runnable rearm = new Runnable() {
        @Override
        public void run() {
            if (!running) return;
            vibrate();
            nextRearm += rearmEvery;
            handler.postAtTime(this, nextRearm);
        }
    };

    private final Runnable applySettings = () -> {
        if (!running) return;
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        int newDuration = Math.max(MIN_DURATION, prefs.getInt("vibDuration", 50));
        int newPause = Math.max(MIN_PAUSE, prefs.getInt("vibPause", 500));
        if (newDuration != duration || newPause != pause) playPattern();
    };

    // Waits for the slider to settle, so dragging does not restart the pattern constantly.
    private final SharedPreferences.OnSharedPreferenceChangeListener prefsListener = (p, key) -> {
        handler.removeCallbacks(this.applySettings);
        handler.postDelayed(this.applySettings, 300);
    };

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopCue();
            return START_NOT_STICKY;
        }
        startCue();
        return START_NOT_STICKY;
    }

    private void startCue() {
        if (running) return;
        running = true;

        createChannel();
        Notification notification = buildNotification();
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }

        vibrator = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);

        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ChestCue14:cue");
        wakeLock.acquire();

        getSharedPreferences(PREFS_NAME, MODE_PRIVATE).registerOnSharedPreferenceChangeListener(prefsListener);
        playPattern();
        notifyStateChanged();
    }

    // Hands Android one repeating on/off pattern, so the rhythm is timed by the system and small
    // delays in app code cannot add up.
    private void playPattern() {
        handler.removeCallbacks(rearm);
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        // Never below the minimums, even if an older saved value is lower.
        duration = Math.max(MIN_DURATION, prefs.getInt("vibDuration", 50));
        pause = Math.max(MIN_PAUSE, prefs.getInt("vibPause", 500));

        // Each cycle is: half the pause, buzz, rest of the pause. Restarts then land in silence.
        long lead = pause / 2;
        effect = VibrationEffect.createWaveform(
                new long[]{lead, duration, pause - lead},
                new int[]{0, VibrationEffect.DEFAULT_AMPLITUDE, 0},
                0);
        vibrate();

        long period = (long) duration + pause;
        rearmEvery = Math.max(1, REARM_MS / period) * period;
        nextRearm = SystemClock.uptimeMillis() + rearmEvery;
        handler.postAtTime(rearm, nextRearm);
    }

    private void vibrate() {
        // Alarm usage lets the vibration play with the screen off / app in background.
        AudioAttributes attrs = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build();
        vibrator.vibrate(effect, attrs);
    }

    private void stopPattern() {
        getSharedPreferences(PREFS_NAME, MODE_PRIVATE).unregisterOnSharedPreferenceChangeListener(prefsListener);
        handler.removeCallbacks(rearm);
        handler.removeCallbacks(applySettings);
        if (vibrator != null) vibrator.cancel();
    }

    private void stopCue() {
        running = false;
        stopPattern();
        releaseWakeLock();
        notifyStateChanged();
        stopForeground(true);
        stopSelf();
    }

    private void notifyStateChanged() {
        sendBroadcast(new Intent(ACTION_STATE_CHANGED).setPackage(getPackageName()));
    }

    private void releaseWakeLock() {
        if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        wakeLock = null;
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, "Cue running", NotificationManager.IMPORTANCE_LOW);
            channel.setDescription("Shown while the cue vibration is running");
            getSystemService(NotificationManager.class).createNotificationChannel(channel);
        }
    }

    private Notification buildNotification() {
        int piFlags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;

        Intent openIntent = new Intent(this, MainActivity.class);
        openIntent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent openPi = PendingIntent.getActivity(this, 0, openIntent, piFlags);

        Intent stopIntent = new Intent(this, CueService.class).setAction(ACTION_STOP);
        PendingIntent stopPi = PendingIntent.getService(this, 1, stopIntent, piFlags);

        Notification.Builder b = new Notification.Builder(this, CHANNEL_ID)
                .setContentTitle("Cue is running")
                .setContentText("Tap to open, or press STOP")
                .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentIntent(openPi)
                .setOngoing(true)
                .addAction(new Notification.Action.Builder(null, "STOP", stopPi).build());
        return b.build();
    }

    @Override
    public void onDestroy() {
        running = false;
        stopPattern();
        releaseWakeLock();
        notifyStateChanged();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
