// MainActivity.java
package com.example.chestcue14;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.Settings;
import android.text.Html;
import android.text.SpannableStringBuilder;
import android.text.style.URLSpan;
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
    // One tap on -/+ moves to the next round value.
    private static final int DURATION_STEP = 10;
    private static final int PAUSE_STEP = 50;

    private SeekBar vibDurationSeekBar, vibPauseSeekBar;
    private EditText vibDurationInput, vibPauseInput;
    private Button vibOnlyBtn, savePresetBtn, loadPresetBtn;
    private ImageButton vibDurMinus, vibDurPlus, vibPauseMinus, vibPausePlus, lockButton;
    private View lockOverlay;

    private boolean isVibOnlyRunning = false;
    private boolean isLocked = false;

    private int vibDuration = 50;
    private int vibPause = 500;

    private Vibrator vibrator;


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
        showTermsOnFirstRun();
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

        vibDurMinus.setOnClickListener(v -> adjustSeekBar(vibDurationSeekBar, -DURATION_STEP));
        vibDurPlus.setOnClickListener(v -> adjustSeekBar(vibDurationSeekBar, DURATION_STEP));
        vibPauseMinus.setOnClickListener(v -> adjustSeekBar(vibPauseSeekBar, -PAUSE_STEP));
        vibPausePlus.setOnClickListener(v -> adjustSeekBar(vibPauseSeekBar, PAUSE_STEP));

        vibOnlyBtn.setOnClickListener(v -> toggleVibOnly());

        savePresetBtn.setOnClickListener(v -> showSavePresetDialog());
        loadPresetBtn.setOnClickListener(v -> showLoadPresetDialog());
        findViewById(R.id.supportBtn).setOnClickListener(v -> showSupportDialog());

        lockButton.setOnClickListener(v -> toggleLock());
        lockOverlay.setOnTouchListener((v, event) -> true);

    }

    private void toggleVibOnly() {
        // Apply a number still sitting in a box, so what is shown is what runs.
        commitInput(vibDurationInput, vibDurationSeekBar);
        commitInput(vibPauseInput, vibPauseSeekBar);
        // Decide from the UI state, not CueService.running: the service flips that flag a moment later.
        boolean wasRunning = isVibOnlyRunning;
        if (wasRunning) {
            stopCueService();
        } else {
            startCueService();
            if (Build.VERSION.SDK_INT >= 33
                    && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                // Needed so the "Cue is running" notification (with STOP) is visible. The cue starts anyway.
                // The battery prompt follows in onRequestPermissionsResult so two dialogs never overlap.
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 100);
            } else {
                askBatteryExemptionOnce();
            }
        }
        updateCueButton(!wasRunning);
    }
    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == 100) {
            askBatteryExemptionOnce();
        }
    }

    /** Asks Android to exempt the app from battery optimization. Asked once only, and skipped if already exempt. */
    private void askBatteryExemptionOnce() {
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        if (pm == null || pm.isIgnoringBatteryOptimizations(getPackageName())) return;

        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        if (prefs.getBoolean("batteryPrompted", false)) return;
        prefs.edit().putBoolean("batteryPrompted", true).apply();

        try {
            startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:" + getPackageName())));
        } catch (ActivityNotFoundException e) {
            try {
                startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            } catch (ActivityNotFoundException ignored) {
                // No settings screen available on this device; nothing more to do.
            }
        }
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

    private final BroadcastReceiver cueStateReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            updateCueButton(CueService.running);
        }
    };
    private boolean cueReceiverRegistered = false;

    @Override
    protected void onResume() {
        super.onResume();
        IntentFilter filter = new IntentFilter(CueService.ACTION_STATE_CHANGED);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(cueStateReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(cueStateReceiver, filter);
        }
        cueReceiverRegistered = true;
        // The cue may have been stopped from the notification while the app was away.
        updateCueButton(CueService.running);
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (cueReceiverRegistered) {
            unregisterReceiver(cueStateReceiver);
            cueReceiverRegistered = false;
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
            dialog.dismiss();
            showPresetActionsDialog(selected);
        });

        closeBtn.setOnClickListener(v -> dialog.dismiss());

        dialog.show();
    }
    private void showPresetActionsDialog(String name) {
        View v = getLayoutInflater().inflate(R.layout.dialog_preset_actions, null);
        TextView title = v.findViewById(R.id.presetActionTitle);
        Button loadBtn = v.findViewById(R.id.presetLoadBtn);
        Button deleteBtn = v.findViewById(R.id.presetDeleteBtn);
        Button cancelBtn = v.findViewById(R.id.presetCancelBtn);

        title.setText("Preset: " + name);

        AlertDialog d = new AlertDialog.Builder(this)
                .setView(v)
                .setCancelable(true)
                .create();

        loadBtn.setOnClickListener(x -> {
            d.dismiss();
            loadNamedPreset(name);
        });

        // Two taps to delete, so a slip of the finger cannot remove a preset.
        final boolean[] confirming = {false};
        deleteBtn.setOnClickListener(x -> {
            if (!confirming[0]) {
                confirming[0] = true;
                deleteBtn.setText("Tap again to delete");
            } else {
                d.dismiss();
                deletePreset(name);
            }
        });

        cancelBtn.setOnClickListener(x -> d.dismiss());

        d.show();
    }
    private void loadNamedPreset(String name) {
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        String jsonStr = prefs.getString("preset_" + name, null);
        if (jsonStr != null) {
            try {
                JSONObject json = new JSONObject(jsonStr);
                vibDuration = Math.max(CueService.MIN_DURATION, json.getInt("vibDuration"));
                vibPause = Math.max(CueService.MIN_PAUSE, json.getInt("vibPause"));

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
        vibDuration = Math.max(CueService.MIN_DURATION, prefs.getInt("vibDuration", 50));
        vibPause = Math.max(CueService.MIN_PAUSE, prefs.getInt("vibPause", 500));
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
                // Below the minimum may just be half-typed ("5" of "500"): wait until typing ends.
                if (value < seekBar.getMin()) return;
                seekBar.setProgress(value);
            }
        });
        input.setOnFocusChangeListener((v, hasFocus) -> {
            if (!hasFocus) commitInput(input, seekBar);
        });
        input.setOnEditorActionListener((v, actionId, event) -> {
            commitInput(input, seekBar);
            return false; // keep the default: close the keyboard
        });
    }

    // Applies the typed number (the SeekBar keeps it within its min and max) and shows the result.
    // An empty box goes back to the current value.
    private void commitInput(EditText input, SeekBar seekBar) {
        String text = input.getText().toString().trim();
        if (!text.isEmpty()) {
            try {
                seekBar.setProgress(Integer.parseInt(text));
            } catch (NumberFormatException ignored) {
                // Not a number: the current value is shown again below.
            }
        }
        setInputTextIfChanged(input, seekBar.getProgress());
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
        int step = Math.abs(delta);
        int current = seekBar.getProgress();
        // Next multiple of the step, so 57 goes to 60 or 50 rather than 67 or 47.
        int value = delta > 0 ? (current / step + 1) * step : ((current - 1) / step) * step;
        value = Math.max(seekBar.getMin(), Math.min(value, seekBar.getMax()));
        seekBar.setProgress(value);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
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
    // Safety terms must be accepted once before the app can be used.
    private void showTermsOnFirstRun() {
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        if (prefs.getBoolean("termsAccepted", false)) return;

        View dialogView = getLayoutInflater().inflate(R.layout.dialog_terms, null);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setView(dialogView)
                .setCancelable(false)
                .create();

        dialogView.findViewById(R.id.termsAgreeBtn).setOnClickListener(v -> {
            prefs.edit().putBoolean("termsAccepted", true).apply();
            dialog.dismiss();
        });
        dialogView.findViewById(R.id.termsDeclineBtn).setOnClickListener(v -> {
            dialog.dismiss();
            finish();
        });

        dialog.show();
    }

    private void showSupportDialog() {
        View dialogView = getLayoutInflater().inflate(R.layout.dialog_support, null);
        AlertDialog dialog = new AlertDialog.Builder(this).setView(dialogView).create();

        dialogView.findViewById(R.id.copyGcashBtn).setOnClickListener(v -> {
            android.content.ClipboardManager clipboard =
                    (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("GCash number", "09512480815"));
            Toast.makeText(this, "GCash number copied", Toast.LENGTH_LONG).show();
        });
        dialogView.findViewById(R.id.followFacebookBtn).setOnClickListener(v -> openFacebook());
        dialogView.findViewById(R.id.supportCloseBtn).setOnClickListener(v -> dialog.dismiss());

        dialog.show();
    }
    private void openFacebook() {
        String facebookUrl = "https://www.facebook.com/dako.oten.1234";
        Intent intent;
        try {
            // Open in Facebook app if installed
            getPackageManager().getPackageInfo("com.facebook.katana", 0);
            intent = new Intent(Intent.ACTION_VIEW, Uri.parse("fb://facewebmodal/f?href=" + facebookUrl));
        } catch (PackageManager.NameNotFoundException e) {
            // Otherwise open in browser
            intent = new Intent(Intent.ACTION_VIEW, Uri.parse(facebookUrl));
        }
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "No app can open Facebook", Toast.LENGTH_LONG).show();
        }
    }
    private void checkForAppUpdate() {
        new Thread(() -> {
            HttpURLConnection conn = null;
            try {
                URL url = new URL("https://amaz-4e4ef-default-rtdb.firebaseio.com/update.json");
                conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("GET");
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(10000);
                conn.connect();
                if (conn.getResponseCode() != 200) return;

                StringBuilder builder = new StringBuilder();
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(conn.getInputStream()))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        builder.append(line);
                        if (builder.length() > 20000) return; // far larger than any real notice
                    }
                }

                JSONObject json = new JSONObject(builder.toString());
                String message = json.getString("update_message");
                String link = json.getString("update_url");

                // The database is remote data: only accept a short message and an https link.
                if (message.length() > 2000 || !isSafeUpdateLink(link)) return;

                runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed()) showUpdateDialog(message, link);
                });

            } catch (Exception e) {
                e.printStackTrace();
                // Update notice is optional; fail silently.
            } finally {
                if (conn != null) conn.disconnect();
            }
        }).start();
    }

    /** Only plain https links with a host are allowed to be opened from the remote update notice. */
    private boolean isSafeUpdateLink(String link) {
        try {
            Uri uri = Uri.parse(link);
            return "https".equalsIgnoreCase(uri.getScheme())
                    && uri.getHost() != null && !uri.getHost().isEmpty();
        } catch (Exception e) {
            return false;
        }
    }

    private void showUpdateDialog(String htmlMessage, String updateLink) {
        View dialogView = getLayoutInflater().inflate(R.layout.dialog_update, null);

        TextView updateMessage = dialogView.findViewById(R.id.updateMessage);
        Button updateNowBtn = dialogView.findViewById(R.id.updateNowBtn);
        Button laterBtn = dialogView.findViewById(R.id.laterBtn);

        // Keep bold/line breaks from the HTML, but drop any links hidden inside the message text.
        SpannableStringBuilder styled = new SpannableStringBuilder(Html.fromHtml(htmlMessage, Html.FROM_HTML_MODE_LEGACY));
        for (URLSpan span : styled.getSpans(0, styled.length(), URLSpan.class)) {
            styled.removeSpan(span);
        }
        updateMessage.setText(styled);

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
