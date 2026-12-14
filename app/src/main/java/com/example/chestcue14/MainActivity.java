// MainActivity.java
package com.example.chestcue14;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.text.Html;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.*;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.*;

public class MainActivity extends Activity {
    private static final int STEP = 5;

    private SeekBar vibDurationSeekBar, vibPauseSeekBar;
    private EditText vibDurationInput, vibPauseInput;
    private Button vibOnlyBtn, savePresetBtn, loadPresetBtn;
    private ImageButton vibDurMinus, vibDurPlus, vibPauseMinus, vibPausePlus, lockButton;
    private View lockOverlay;

    private boolean isVibOnlyRunning = false;
    private boolean isLocked = false;

    private int vibDuration = 50;
    private int vibPause = 500;

    private Handler vibOnlyHandler = new Handler();
    private Vibrator vibrator;

    private Runnable vibOnlyRunnable;

    private static final String PREFS_NAME = "CueSettings";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        applySystemBarInsets();
        checkForAppUpdate(); // Fetch + show update dialog

        initViews();
        initListeners();
        loadSettings();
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




    }

    private void applySystemBarInsets() {
        // Android 15 (targetSdk 35) draws apps edge-to-edge. Pad the root so content stays clear of
        // the status bar, navigation bar, display cutout and keyboard.
        View root = findViewById(R.id.rootLayout);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            int left, top, right, bottom;
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                android.graphics.Insets ime = insets.getInsets(WindowInsets.Type.ime());
                left = bars.left;
                top = bars.top;
                right = bars.right;
                bottom = Math.max(bars.bottom, ime.bottom);
            } else {
                left = insets.getSystemWindowInsetLeft();
                top = insets.getSystemWindowInsetTop();
                right = insets.getSystemWindowInsetRight();
                bottom = insets.getSystemWindowInsetBottom();
            }
            v.setPadding(left, top, right, bottom);
            return insets;
        });
        root.requestApplyInsets();
    }

    private void initViews() {


        vibDurationSeekBar = findViewById(R.id.vibDurationSeekBar);
        vibPauseSeekBar = findViewById(R.id.vibPauseSeekBar);
        vibDurationInput = findViewById(R.id.vibDurationInput);
        vibPauseInput = findViewById(R.id.vibPauseInput);
        vibDurMinus = findViewById(R.id.vibDurMinus);
        vibDurPlus = findViewById(R.id.vibDurPlus);
        vibPauseMinus = findViewById(R.id.vibPauseMinus);
        vibPausePlus = findViewById(R.id.vibPausePlus);
        vibOnlyBtn = findViewById(R.id.vibOnlyBtn);
        savePresetBtn = findViewById(R.id.savePresetBtn);
        loadPresetBtn = findViewById(R.id.loadPresetBtn);
        lockButton = findViewById(R.id.lockButton);
        lockOverlay = findViewById(R.id.lockOverlay);


        vibDurationSeekBar.setMax(1000);
        vibPauseSeekBar.setMax(3000);

        vibrator = (Vibrator) getSystemService(VIBRATOR_SERVICE);
    }

    private void initListeners() {


        vibDurationSeekBar.setOnSeekBarChangeListener(seekListener(value -> {
            vibDuration = value;
            setInputTextIfChanged(vibDurationInput, value);
            saveSettings();
        }));

        vibPauseSeekBar.setOnSeekBarChangeListener(seekListener(value -> {
            vibPause = value;
            setInputTextIfChanged(vibPauseInput, value);
            saveSettings();
        }));

        setupEditTextSync(vibDurationInput, vibDurationSeekBar, 1000);
        setupEditTextSync(vibPauseInput, vibPauseSeekBar, 3000);

        vibDurMinus.setOnClickListener(v -> adjustSeekBar(vibDurationSeekBar, -STEP));
        vibDurPlus.setOnClickListener(v -> adjustSeekBar(vibDurationSeekBar, STEP));
        vibPauseMinus.setOnClickListener(v -> adjustSeekBar(vibPauseSeekBar, -STEP));
        vibPausePlus.setOnClickListener(v -> adjustSeekBar(vibPauseSeekBar, STEP));

        vibOnlyBtn.setOnClickListener(v -> toggleVibOnly());

        savePresetBtn.setOnClickListener(v -> showSavePresetDialog());
        loadPresetBtn.setOnClickListener(v -> showLoadPresetDialog());

        lockButton.setOnClickListener(v -> toggleLock());
        lockOverlay.setOnTouchListener((v, event) -> true);

    }

    private void toggleVibOnly() {
        if (CueService.running) {
            stopCueService();
        } else {
            if (Build.VERSION.SDK_INT >= 33
                    && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                // Needed so the "Cue is running" notification (with STOP) is visible. The cue starts anyway.
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 100);
            }
            startCueService();
        }
        updateCueButton(CueService.running);
    }

    private void startCueService() {
        Intent i = new Intent(this, CueService.class).setAction(CueService.ACTION_START);
        startForegroundService(i);
        // The service sets CueService.running itself; reflect the request right away.
        isVibOnlyRunning = true;
    }

    private void stopCueService() {
        Intent i = new Intent(this, CueService.class).setAction(CueService.ACTION_STOP);
        startService(i);
        isVibOnlyRunning = false;
    }

    private void updateCueButton(boolean running) {
        isVibOnlyRunning = running;
        vibOnlyBtn.setText(running ? "STOP" : "START");
        vibOnlyBtn.setSelected(running); // red while running (see drawable/btn_start)
    }

    @Override
    protected void onResume() {
        super.onResume();
        // The cue may have been stopped from the notification while the app was away.
        updateCueButton(CueService.running);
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

        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, R.layout.preset_list_item, presetNames);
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
    private void loadNamedPreset(String name) {
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        String jsonStr = prefs.getString("preset_" + name, null);
        if (jsonStr != null) {
            try {
                JSONObject json = new JSONObject(jsonStr);
                vibDuration = json.getInt("vibDuration");
                vibPause = json.getInt("vibPause");

                vibDurationSeekBar.setProgress(vibDuration);
                vibPauseSeekBar.setProgress(vibPause);
                vibDurationInput.setText(String.valueOf(vibDuration));
                vibPauseInput.setText(String.valueOf(vibPause));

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
                if (s.length() == 0) return; // user is retyping: leave the saved value alone
                int value;
                try {
                    value = Integer.parseInt(s.toString());
                } catch (NumberFormatException e) {
                    return;
                }
                if (value > max) {
                    // Too big: keep the largest allowed value. Editing s runs this watcher again.
                    s.replace(0, s.length(), String.valueOf(max));
                    return;
                }
                seekBar.setProgress(value);
            }
        });
        input.setOnFocusChangeListener((v, hasFocus) -> {
            // Left the box empty: show the current value again.
            if (!hasFocus && input.getText().toString().trim().isEmpty()) {
                setInputTextIfChanged(input, seekBar.getProgress());
            }
        });
    }

    // Updates a number box only when its text really differs. Calling setText on the box the user is
    // typing in moves the cursor to the start, which made typed digits come out reversed.
    private void setInputTextIfChanged(EditText input, int value) {
        String text = String.valueOf(value);
        if (!input.getText().toString().equals(text)) {
            input.setText(text);
            input.setSelection(text.length());
        }
    }

    private void adjustSeekBar(SeekBar seekBar, int delta) {
        int value = seekBar.getProgress() + delta;
        value = Math.max(0, Math.min(value, seekBar.getMax()));
        seekBar.setProgress(value);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        vibOnlyHandler.removeCallbacks(vibOnlyRunnable);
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
