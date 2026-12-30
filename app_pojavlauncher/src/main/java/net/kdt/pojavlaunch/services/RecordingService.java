package net.kdt.pojavlaunch.services;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.MediaRecorder;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.WindowManager;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;

import net.kdt.pojavlaunch.MainActivity;
import net.kdt.pojavlaunch.R;

import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public final class RecordingService extends Service {
    public static final String ACTION_START = "net.kdt.pojavlaunch.action.START_RECORDING";
    public static final String ACTION_STOP = "net.kdt.pojavlaunch.action.STOP_RECORDING";
    public static final String EXTRA_RESULT_CODE = "recording.result_code";
    public static final String EXTRA_RESULT_DATA = "recording.result_data";

    private static final String CHANNEL_ID = "screen_recording";
    private static final int NOTIFICATION_ID = 3;
    private static final String TAG = "RecordingService";

    private MediaProjection mediaProjection;
    private MediaRecorder mediaRecorder;
    private VirtualDisplay virtualDisplay;
    private File outputFile;
    private boolean isRecording;

    private final MediaProjection.Callback projectionCallback = new MediaProjection.Callback() {
        @Override
        public void onStop() {
            stopRecording();
            stopSelf();
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopRecording();
            stopSelf(startId);
            return START_NOT_STICKY;
        }
        if (intent == null || !ACTION_START.equals(intent.getAction())) {
            stopSelf(startId);
            return START_NOT_STICKY;
        }
        if (isRecording) return START_NOT_STICKY;

        try {
            startRecording(intent);
        } catch (IOException | RuntimeException exception) {
            Log.e(TAG, "Unable to start screen and microphone recording", exception);
            releaseResources(false);
            if (outputFile != null && outputFile.exists() && !outputFile.delete()) {
                Log.w(TAG, "Unable to delete incomplete recording " + outputFile);
            }
            stopForeground(true);
            stopSelf(startId);
            NotificationManager notificationManager =
                    (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (notificationManager != null) {
                notificationManager.notify(NOTIFICATION_ID,
                        createNotification(getString(R.string.recording_start_failed), false));
            }
        }
        return START_NOT_STICKY;
    }

    private void startRecording(Intent intent) throws IOException {
        int resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0);
        Intent resultData = intent.getParcelableExtra(EXTRA_RESULT_DATA);
        if (resultData == null) throw new IllegalArgumentException("Screen capture consent data is missing");

        startForegroundWithProjectionType();

        MediaProjectionManager projectionManager =
                (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
        if (projectionManager == null) throw new IllegalStateException("MediaProjection is unavailable");
        mediaProjection = projectionManager.getMediaProjection(resultCode, resultData);
        if (mediaProjection == null) throw new IllegalStateException("Screen capture permission was not granted");
        mediaProjection.registerCallback(projectionCallback, new Handler(Looper.getMainLooper()));

        DisplayMetrics displayMetrics = new DisplayMetrics();
        WindowManager windowManager = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
        if (windowManager == null) throw new IllegalStateException("Display metrics are unavailable");
        windowManager.getDefaultDisplay().getRealMetrics(displayMetrics);
        int width = displayMetrics.widthPixels & ~1;
        int height = displayMetrics.heightPixels & ~1;
        if (width <= 0 || height <= 0) throw new IllegalStateException("Invalid display dimensions");

        File moviesDirectory = getExternalFilesDir(Environment.DIRECTORY_MOVIES);
        if (moviesDirectory == null) moviesDirectory = new File(getFilesDir(), "movies");
        if (!moviesDirectory.exists() && !moviesDirectory.mkdirs()) {
            throw new IOException("Unable to create the recording directory");
        }
        String timestamp = new SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.US).format(new Date());
        outputFile = new File(moviesDirectory, "JG-Recording-" + timestamp + ".mp4");

        mediaRecorder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                ? new MediaRecorder(this) : new MediaRecorder();
        mediaRecorder.setAudioSource(MediaRecorder.AudioSource.MIC);
        mediaRecorder.setVideoSource(MediaRecorder.VideoSource.SURFACE);
        mediaRecorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
        mediaRecorder.setOutputFile(outputFile.getAbsolutePath());
        mediaRecorder.setVideoSize(width, height);
        mediaRecorder.setVideoFrameRate(30);
        mediaRecorder.setVideoEncodingBitRate(Math.max(width * height * 5, 2_000_000));
        mediaRecorder.setVideoEncoder(MediaRecorder.VideoEncoder.H264);
        mediaRecorder.setAudioEncodingBitRate(128_000);
        mediaRecorder.setAudioSamplingRate(44_100);
        mediaRecorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
        mediaRecorder.prepare();

        virtualDisplay = mediaProjection.createVirtualDisplay(
                "JG Launcher screen recording",
                width,
                height,
                displayMetrics.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                mediaRecorder.getSurface(),
                null,
                new Handler(Looper.getMainLooper()));
        if (virtualDisplay == null) throw new IllegalStateException("Unable to create screen capture display");

        mediaRecorder.start();
        isRecording = true;
        NotificationManager notificationManager =
                (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (notificationManager != null) {
            notificationManager.notify(NOTIFICATION_ID,
                    createNotification(getString(R.string.recording_notification_active), true));
        }
    }

    private void startForegroundWithProjectionType() {
        Notification notification = createNotification(
                getString(R.string.recording_notification_active), true);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            startForeground(NOTIFICATION_ID, notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                            | ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }
    }

    private Notification createNotification(String contentText, boolean showStopAction) {
        Intent activityIntent = new Intent(this, MainActivity.class)
                .setFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
        PendingIntent contentPendingIntent = PendingIntent.getActivity(this, 0, activityIntent,
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.M ? PendingIntent.FLAG_IMMUTABLE : 0);

        NotificationCompat.Builder builder = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.notif_icon)
                .setContentTitle(getString(R.string.recording_notification_title))
                .setContentText(contentText)
                .setContentIntent(contentPendingIntent)
                .setOngoing(showStopAction)
                .setOnlyAlertOnce(true);
        if (showStopAction) {
            Intent stopIntent = new Intent(this, RecordingService.class).setAction(ACTION_STOP);
            PendingIntent stopPendingIntent = PendingIntent.getService(this, NOTIFICATION_ID, stopIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT
                            | (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                            ? PendingIntent.FLAG_IMMUTABLE : 0));
            builder.addAction(android.R.drawable.ic_media_pause,
                    getString(R.string.recording_stop), stopPendingIntent);
        }
        return builder.build();
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
                getString(R.string.recording_notification_title), NotificationManager.IMPORTANCE_LOW);
        NotificationManager notificationManager =
                (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (notificationManager != null) notificationManager.createNotificationChannel(channel);
    }

    private void stopRecording() {
        boolean wasRecording = isRecording;
        releaseResources(true);
        stopForeground(true);

        if (wasRecording && outputFile != null && outputFile.isFile() && outputFile.length() > 0) {
            NotificationManager notificationManager =
                    (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (notificationManager != null) {
                notificationManager.notify(NOTIFICATION_ID,
                        createNotification(getString(R.string.recording_notification_saved,
                                outputFile.getAbsolutePath()), false));
            }
        }
    }

    private void releaseResources(boolean finalizeRecording) {
        if (virtualDisplay != null) {
            try {
                virtualDisplay.release();
            } catch (RuntimeException exception) {
                Log.e(TAG, "Unable to release virtual display", exception);
            }
            virtualDisplay = null;
        }
        if (mediaRecorder != null) {
            if (finalizeRecording && isRecording) {
                try {
                    mediaRecorder.stop();
                } catch (RuntimeException exception) {
                    Log.e(TAG, "Recording could not be finalized", exception);
                    if (outputFile != null && outputFile.exists() && !outputFile.delete()) {
                        Log.w(TAG, "Unable to delete incomplete recording " + outputFile);
                    }
                }
            }
            try {
                mediaRecorder.reset();
            } catch (RuntimeException exception) {
                Log.e(TAG, "Unable to reset media recorder", exception);
            }
            try {
                mediaRecorder.release();
            } catch (RuntimeException exception) {
                Log.e(TAG, "Unable to release media recorder", exception);
            }
            mediaRecorder = null;
        }
        isRecording = false;
        if (mediaProjection != null) {
            try {
                mediaProjection.unregisterCallback(projectionCallback);
                mediaProjection.stop();
            } catch (RuntimeException exception) {
                Log.e(TAG, "Unable to stop media projection cleanly", exception);
            }
            mediaProjection = null;
        }
    }

    @Override
    public void onDestroy() {
        stopRecording();
        super.onDestroy();
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
