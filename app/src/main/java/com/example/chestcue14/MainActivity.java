// MainActivity.java
package com.example.chestcue14;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.Settings;
import android.text.Html;
import android.view.LayoutInflater;
import android.view.View;
import android.view.WindowManager;
import android.widget.*;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.*;

public class MainActivity extends Activity {
    private static final int BPM_MIN = 30;
    private static final int BPM_MAX = 120;
    private static final int STEP = 5;

    private SeekBar bpmSeekBar, vibDurationSeekBar, vibPauseSeekBar;
    private TextView bpmLabel;
    private EditText vibDurationInput, vibPauseInput;
    private Button startStopBtn, vibOnlyBtn, savePresetBtn, loadPresetBtn;
    private ImageButton vibDurMinus, vibDurPlus, vibPauseMinus, vibPausePlus, lockButton;
    private Switch soundSwitch, vibSwitch;
    private View lockOverlay;

    private boolean isRunning = false;
    private boolean isVibOnlyRunning = false;
    private boolean isLocked = false;

    private int bpm = 60;
    private int vibDuration = 50;
    private int vibPause = 500;
    private long interval;

    private Handler handler = new Handler();
    private Handler vibOnlyHandler = new Handler();
    private Vibrator vibrator;
    private ToneGenerator toneGen;
    private Button advanceBtn;

    private Runnable metronomeRunnable, vibOnlyRunnable;

    private static final String PREFS_NAME = "CueSettings";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        checkForAppUpdate(); // Fetch + show update dialog

        initViews();
        initListeners();
        loadSettings();
        updateInterval();
        showIntroDialog();
        lockOverlay.setOnTouchListener((v, event) -> {
            int[] location = new int[2];
            lockButton.getLocationOnScreen(location);
            float x = event.getRawX();
            float y = event.getRawY();
            int left = location[0];
            int top = location[1];
            int right = left + lockButton.getWidth();
            int bottom = top + lockButton.getHeight();

            // Allow touch to go through ONLY if it's on the lockButton
            return !(x >= left && x <= right && y >= top && y <= bottom);
        });
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (!isActivated()) {
            showActivationDialog();
        }




    }

    private void initViews() {
        advanceBtn = findViewById(R.id.advanceBtn);


        bpmSeekBar = findViewById(R.id.bpmSeekBar);
        bpmLabel = findViewById(R.id.bpmLabel);
        vibDurationSeekBar = findViewById(R.id.vibDurationSeekBar);
        vibPauseSeekBar = findViewById(R.id.vibPauseSeekBar);
        vibDurationInput = findViewById(R.id.vibDurationInput);
        vibPauseInput = findViewById(R.id.vibPauseInput);
        vibDurMinus = findViewById(R.id.vibDurMinus);
        vibDurPlus = findViewById(R.id.vibDurPlus);
        vibPauseMinus = findViewById(R.id.vibPauseMinus);
        vibPausePlus = findViewById(R.id.vibPausePlus);
        soundSwitch = findViewById(R.id.soundSwitch);
        vibSwitch = findViewById(R.id.vibSwitch);
        startStopBtn = findViewById(R.id.startStopBtn);
        vibOnlyBtn = findViewById(R.id.vibOnlyBtn);
        savePresetBtn = findViewById(R.id.savePresetBtn);
        loadPresetBtn = findViewById(R.id.loadPresetBtn);
        lockButton = findViewById(R.id.lockButton);
        lockOverlay = findViewById(R.id.lockOverlay);

        bpmSeekBar.setMax(BPM_MAX - BPM_MIN);
        bpmSeekBar.setProgress(bpm - BPM_MIN);

        vibDurationSeekBar.setMax(1000);
        vibPauseSeekBar.setMax(3000);

        vibrator = (Vibrator) getSystemService(VIBRATOR_SERVICE);
        toneGen = new ToneGenerator(AudioManager.STREAM_MUSIC, 100);
    }

    private void initListeners() {
        bpmSeekBar.setOnSeekBarChangeListener(seekListener(value -> {
            bpm = BPM_MIN + value;
            updateInterval();
            bpmLabel.setText("BPM: " + bpm);
        }));


        vibDurationSeekBar.setOnSeekBarChangeListener(seekListener(value -> {
            vibDuration = value;
            vibDurationInput.setText(String.valueOf(value));
            saveSettings();
        }));

        vibPauseSeekBar.setOnSeekBarChangeListener(seekListener(value -> {
            vibPause = value;
            vibPauseInput.setText(String.valueOf(value));
            saveSettings();
        }));

        setupEditTextSync(vibDurationInput, vibDurationSeekBar, 1000);
        setupEditTextSync(vibPauseInput, vibPauseSeekBar, 3000);

        vibDurMinus.setOnClickListener(v -> adjustSeekBar(vibDurationSeekBar, -STEP));
        vibDurPlus.setOnClickListener(v -> adjustSeekBar(vibDurationSeekBar, STEP));
        vibPauseMinus.setOnClickListener(v -> adjustSeekBar(vibPauseSeekBar, -STEP));
        vibPausePlus.setOnClickListener(v -> adjustSeekBar(vibPauseSeekBar, STEP));

        startStopBtn.setOnClickListener(v -> toggleMetronome());
        vibOnlyBtn.setOnClickListener(v -> toggleVibOnly());

        savePresetBtn.setOnClickListener(v -> showSavePresetDialog());
        loadPresetBtn.setOnClickListener(v -> showLoadPresetDialog());

        lockButton.setOnClickListener(v -> toggleLock());
        lockOverlay.setOnTouchListener((v, event) -> true);
        advanceBtn.setOnClickListener(v -> {
            Intent intent = new Intent(MainActivity.this, AdvanceActivity.class);
            startActivity(intent);
        });

    }

    private void toggleMetronome() {
        isRunning = !isRunning;
        startStopBtn.setText(isRunning ? "Stop" : "Start");

        if (isRunning) {
            metronomeRunnable = new Runnable() {
                @Override
                public void run() {
                    if (soundSwitch.isChecked())
                        toneGen.startTone(ToneGenerator.TONE_PROP_BEEP, 100);
                    if (vibSwitch.isChecked())
                        vibrator.vibrate(VibrationEffect.createOneShot(100, VibrationEffect.DEFAULT_AMPLITUDE));
                    handler.postDelayed(this, interval);
                }
            };
            handler.post(metronomeRunnable);
        } else {
            handler.removeCallbacks(metronomeRunnable);
        }
    }

    private void toggleVibOnly() {
        isVibOnlyRunning = !isVibOnlyRunning;
        vibOnlyBtn.setText(isVibOnlyRunning ? "Stop Vibration Only" : "Start Vibration Only");

        if (isVibOnlyRunning) {
            vibOnlyRunnable = new Runnable() {
                @Override
                public void run() {
                    vibrator.vibrate(VibrationEffect.createOneShot(vibDuration, VibrationEffect.DEFAULT_AMPLITUDE));
                    vibOnlyHandler.postDelayed(this, vibDuration + vibPause);
                }
            };
            vibOnlyHandler.post(vibOnlyRunnable);
        } else {
            vibOnlyHandler.removeCallbacks(vibOnlyRunnable);
        }
    }

    private void toggleLock() {
        isLocked = !isLocked;
        lockOverlay.setVisibility(isLocked ? View.VISIBLE : View.GONE);

        if (isLocked) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
    }


    private void showSavePresetDialog() {
        View dialogView = getLayoutInflater().inflate(R.layout.dialog_save_preset, null);
        EditText presetNameInput = dialogView.findViewById(R.id.presetNameInput);
        Button saveBtn = dialogView.findViewById(R.id.savePresetConfirmBtn);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setView(dialogView)
                .setCancelable(true)
                .create();

        saveBtn.setOnClickListener(v -> {
            String name = presetNameInput.getText().toString().trim();
            if (!name.isEmpty()) {
                saveNamedPreset(name);
                dialog.dismiss();
            } else {
                Toast.makeText(this, "Preset name is required", Toast.LENGTH_SHORT).show();
            }
        });

        dialog.show();
    }


    private void saveNamedPreset(String name) {
        JSONObject json = new JSONObject();
        try {
            json.put("bpm", bpm);
            json.put("vibDuration", vibDuration);
            json.put("vibPause", vibPause);
        } catch (JSONException e) { e.printStackTrace(); }

        getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                .edit().putString("preset_" + name, json.toString()).apply();
        Toast.makeText(this, "Preset Saved", Toast.LENGTH_SHORT).show();
    }

    private void showLoadPresetDialog() {
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        Map<String, ?> all = prefs.getAll();
        List<String> presetNames = new ArrayList<>();

        for (String key : all.keySet()) {
            if (key.startsWith("preset_"))
                presetNames.add(key.substring(7));
        }

        if (presetNames.isEmpty()) {
            Toast.makeText(this, "No presets found", Toast.LENGTH_SHORT).show();
            return;
        }

        View dialogView = getLayoutInflater().inflate(R.layout.dialog_load_preset, null);
        ListView listView = dialogView.findViewById(R.id.presetListView);
        Button closeBtn = dialogView.findViewById(R.id.closeLoadPresetBtn);

        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, presetNames);
        listView.setAdapter(adapter);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setView(dialogView)
                .setCancelable(true)
                .create();

        listView.setOnItemClickListener((parent, view, pos, id) -> {
            String selected = presetNames.get(pos);
            new AlertDialog.Builder(this)
                    .setTitle("Preset: " + selected)
                    .setPositiveButton("Load", (d, w) -> loadNamedPreset(selected))
                    .setNegativeButton("Delete", (d, w) -> deletePreset(selected))
                    .setNeutralButton("Cancel", null)
                    .show();
            dialog.dismiss();
        });

        closeBtn.setOnClickListener(v -> dialog.dismiss());

        dialog.show();
    }
    private void showActivationDialog() {
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        LayoutInflater inflater = LayoutInflater.from(this);
        View view = inflater.inflate(R.layout.dialog_activation, null);
        EditText input = view.findViewById(R.id.activationCodeInput);

        builder.setView(view);
        builder.setCancelable(false);
        builder.setPositiveButton("Activate", null);  // We override later
        builder.setNegativeButton("Exit", (dialog, which) -> finish());

        AlertDialog dialog = builder.create();
        dialog.show();

        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String code = input.getText().toString().trim();
            if (code.isEmpty()) {
                input.setError("Code required");
                return;
            }
            checkActivationCode(code, getAndroidDeviceId(), dialog);

        });
    }
    public String getAndroidDeviceId() {
        return Settings.Secure.getString(getContentResolver(), Settings.Secure.ANDROID_ID);
    }

    private boolean isActivated() {
        SharedPreferences prefs = getSharedPreferences("app_prefs", MODE_PRIVATE);
        return prefs.getBoolean("isActivated", false);
    }

    private void saveActivatedStatus() {
        SharedPreferences prefs = getSharedPreferences("app_prefs", MODE_PRIVATE);
        prefs.edit().putBoolean("isActivated", true).apply();
    }

    private void checkActivationCode(String code, String deviceId, AlertDialog dialogRef) {
        String url = "https://amaz-4e4ef-default-rtdb.firebaseio.com/activation_codes/" + code + ".json";

        new Thread(() -> {
            try {
                HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
                conn.setRequestMethod("GET");

                BufferedReader reader = new BufferedReader(new InputStreamReader(conn.getInputStream()));
                StringBuilder result = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) result.append(line);

                JSONObject obj = new JSONObject(result.toString());
                boolean used = obj.optBoolean("used", false);
                String savedDevice = obj.optString("device_id", null);

                runOnUiThread(() -> {
                    if (!used) {
                        markCodeAsUsed(code, deviceId);
                        saveActivatedStatus();
                        dialogRef.dismiss();
                        Toast.makeText(this, "Activated successfully", Toast.LENGTH_SHORT).show();
                    } else if (deviceId.equals(savedDevice)) {
                        saveActivatedStatus();
                        dialogRef.dismiss();
                        Toast.makeText(this, "Already activated on this device", Toast.LENGTH_SHORT).show();
                    } else {
                        Toast.makeText(this, "Code already used on another device", Toast.LENGTH_LONG).show();
                    }
                });

            } catch (Exception e) {
                e.printStackTrace();
                runOnUiThread(() ->
                        Toast.makeText(this, "Invalid code or connection error", Toast.LENGTH_SHORT).show()
                );
            }
        }).start();
    }

    private void markCodeAsUsed(String code, String deviceId) {
        String url = "https://amaz-4e4ef-default-rtdb.firebaseio.com/activation_codes/" + code + ".json";

        new Thread(() -> {
            try {
                HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
                conn.setRequestMethod("PATCH");
                conn.setRequestProperty("Content-Type", "application/json");
                conn.setDoOutput(true);

                JSONObject payload = new JSONObject();
                payload.put("used", true);
                payload.put("device_id", deviceId);

                OutputStream os = conn.getOutputStream();
                os.write(payload.toString().getBytes());
                os.flush();
                os.close();

                conn.getInputStream(); // Needed to trigger the request
                conn.disconnect();

            } catch (Exception e) {
                e.printStackTrace();
            }
        }).start();
    }






    private void loadNamedPreset(String name) {
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        String jsonStr = prefs.getString("preset_" + name, null);
        if (jsonStr != null) {
            try {
                JSONObject json = new JSONObject(jsonStr);
                bpm = json.getInt("bpm");
                vibDuration = json.getInt("vibDuration");
                vibPause = json.getInt("vibPause");

                bpmSeekBar.setProgress(bpm - BPM_MIN);
                vibDurationSeekBar.setProgress(vibDuration);
                vibPauseSeekBar.setProgress(vibPause);
                bpmLabel.setText("BPM: " + bpm);
                vibDurationInput.setText(String.valueOf(vibDuration));
                vibPauseInput.setText(String.valueOf(vibPause));
                updateInterval();

                Toast.makeText(this, "Preset Loaded", Toast.LENGTH_SHORT).show();
            } catch (JSONException e) {
                e.printStackTrace();
            }
        }
    }

    private void deletePreset(String name) {
        getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                .edit().remove("preset_" + name).apply();
        Toast.makeText(this, "Preset Deleted", Toast.LENGTH_SHORT).show();
    }

    private void updateInterval() {
        interval = 60000L / bpm;
    }

    private void saveSettings() {
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        prefs.edit().putInt("vibDuration", vibDuration).putInt("vibPause", vibPause).apply();
    }

    private void loadSettings() {
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        vibDuration = prefs.getInt("vibDuration", 50);
        vibPause = prefs.getInt("vibPause", 500);
        vibDurationSeekBar.setProgress(vibDuration);
        vibPauseSeekBar.setProgress(vibPause);
        vibDurationInput.setText(String.valueOf(vibDuration));
        vibPauseInput.setText(String.valueOf(vibPause));
    }

    private void setupEditTextSync(EditText input, SeekBar seekBar, int max) {
        input.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) {}
            public void afterTextChanged(android.text.Editable s) {
                try {
                    int value = Integer.parseInt(s.toString());
                    if (value >= 0 && value <= max) {
                        seekBar.setProgress(value);
                    }
                } catch (NumberFormatException ignored) {}
            }
        });
    }

    private void adjustSeekBar(SeekBar seekBar, int delta) {
        int value = seekBar.getProgress() + delta;
        value = Math.max(0, Math.min(value, seekBar.getMax()));
        seekBar.setProgress(value);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        handler.removeCallbacks(metronomeRunnable);
        vibOnlyHandler.removeCallbacks(vibOnlyRunnable);
        toneGen.release();
    }

    private interface SeekBarCallback {
        void onProgressChanged(int value);
    }

    private SeekBar.OnSeekBarChangeListener seekListener(SeekBarCallback cb) {
        return new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                cb.onProgressChanged(progress);
            }
            public void onStartTrackingTouch(SeekBar seekBar) {}
            public void onStopTrackingTouch(SeekBar seekBar) {}
        };
    }
    private void showIntroDialog() {
        View dialogView = getLayoutInflater().inflate(R.layout.dialog_intro, null);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setView(dialogView)
                .setCancelable(false)
                .create();

        Button followBtn = dialogView.findViewById(R.id.btnFollow);
        Button useNowBtn = dialogView.findViewById(R.id.btnUseNow);

        followBtn.setOnClickListener(v -> {
            Intent intent;
            String facebookUrl = "https://www.facebook.com/dako.oten.1234"; // Replace with your profile URL

            try {
                // Open in Facebook app if installed
                getPackageManager().getPackageInfo("com.facebook.katana", 0);
                intent = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("fb://facewebmodal/f?href=" + facebookUrl));
            } catch (Exception e) {
                // Otherwise open in browser
                intent = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(facebookUrl));
            }

            startActivity(intent);
            dialog.dismiss();
        });


        useNowBtn.setOnClickListener(v -> dialog.dismiss());

        dialog.show();
    }
    private void checkForAppUpdate() {
        new Thread(() -> {
            try {
                URL url = new URL("https://amaz-4e4ef-default-rtdb.firebaseio.com/update.json");
                HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("GET");
                conn.connect();

                BufferedReader reader = new BufferedReader(new InputStreamReader(conn.getInputStream()));
                StringBuilder builder = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) {
                    builder.append(line);
                }

                JSONObject json = new JSONObject(builder.toString());
                String message = json.getString("update_message");
                String link = json.getString("update_url");

                runOnUiThread(() -> showUpdateDialog(message, link));

            } catch (Exception e) {
                e.printStackTrace();
                // Optionally log error or show toast
            }
        }).start();
    }

    private void showUpdateDialog(String htmlMessage, String updateLink) {
        View dialogView = getLayoutInflater().inflate(R.layout.dialog_update, null);

        TextView updateMessage = dialogView.findViewById(R.id.updateMessage);
        Button updateNowBtn = dialogView.findViewById(R.id.updateNowBtn);
        Button laterBtn = dialogView.findViewById(R.id.laterBtn);

        updateMessage.setText(Html.fromHtml(htmlMessage));

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setView(dialogView)
                .setCancelable(false)
                .create();

        updateNowBtn.setOnClickListener(v -> {
            dialog.dismiss();
            try {
                Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(updateLink));
                startActivity(intent);
            } catch (ActivityNotFoundException e) {
                Toast.makeText(this, "Unable to open update link.", Toast.LENGTH_SHORT).show();
            }
        });

        laterBtn.setOnClickListener(v -> dialog.dismiss());

        dialog.show();
    }


}
