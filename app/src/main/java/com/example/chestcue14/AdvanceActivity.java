package com.example.chestcue14;

import android.Manifest;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.Bundle;
import android.os.Handler;
import android.provider.Settings;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;

public class AdvanceActivity extends AppCompatActivity {

    private Spinner symptomSpinner;
    private Button playButton, stopButton, bluetoothPromptButton;
    private TextView bluetoothStatusText;

    private Thread audioThread;
    private boolean isPlaying = false;

    private Handler statusHandler = new Handler();
    private Runnable statusChecker;

    String[] symptoms = {"Select Symptom", "Dyskinesia", "Bradykinesia", "Rigidity"};

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_advance);

        // UI references
        symptomSpinner = findViewById(R.id.symptomSpinner);
        playButton = findViewById(R.id.playButton);
        stopButton = findViewById(R.id.stopButton);
        bluetoothPromptButton = findViewById(R.id.bluetoothPromptButton);
        bluetoothStatusText = findViewById(R.id.bluetoothStatusText);

        // Spinner setup
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item, symptoms);
        symptomSpinner.setAdapter(adapter);

        // Guide dialog
        showBluetoothGuideDialog();

        // Button handlers
        bluetoothPromptButton.setOnClickListener(v -> promptBluetooth());
        playButton.setOnClickListener(v -> {
            String selectedSymptom = symptomSpinner.getSelectedItem().toString();
            playSymptomTone(selectedSymptom);
        });
        stopButton.setOnClickListener(v -> stopTone());

        // Start Bluetooth status checker
        startBluetoothStatusChecker();
        Button openGeneratorBtn = findViewById(R.id.openGeneratorBtn);
        LinearLayout generatedResultLayout = findViewById(R.id.generatedResultLayout);
        TextView generatedVibDuration = findViewById(R.id.generatedVibDuration);
        TextView generatedVibPause = findViewById(R.id.generatedVibPause);
        Button applyGeneratedBtn = findViewById(R.id.applyGeneratedBtn);
        EditText vibDurationInput = findViewById(R.id.vibDurationInput);
        EditText vibPauseInput = findViewById(R.id.vibPauseInput);

        openGeneratorBtn.setOnClickListener(v -> showQuestionnaireDialog(generatedResultLayout, generatedVibDuration, generatedVibPause));

        applyGeneratedBtn.setOnClickListener(v -> {
            vibDurationInput.setText(generatedVibDuration.getText().toString().replace("Duration: ", "").replace("ms", "").trim());
            vibPauseInput.setText(generatedVibPause.getText().toString().replace("Pause: ", "").replace("ms", "").trim());
            Toast.makeText(this, "Values applied.", Toast.LENGTH_SHORT).show();
        });

    }

    private void showBluetoothGuideDialog() {
        new AlertDialog.Builder(this)
                .setTitle("Connect to Abduction Speaker")
                .setMessage("Please ensure your abduction Bluetooth speaker is powered on and connected.\n\nIt will deliver the therapeutic audio via your sternum.")
                .setPositiveButton("Open Bluetooth Settings", (dialog, which) -> {
                    startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS));
                })
                .setNegativeButton("Continue", null)
                .show();
    }

    private void promptBluetooth() {
        BluetoothAdapter bluetoothAdapter = BluetoothAdapter.getDefaultAdapter();
        if (bluetoothAdapter == null) {
            Toast.makeText(this, "Bluetooth not supported", Toast.LENGTH_SHORT).show();
            return;
        }

        if (!bluetoothAdapter.isEnabled()) {
            if (ActivityCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
                // TODO: Consider calling
                //    ActivityCompat#requestPermissions
                // here to request the missing permissions, and then overriding
                //   public void onRequestPermissionsResult(int requestCode, String[] permissions,
                //                                          int[] grantResults)
                // to handle the case where the user grants the permission. See the documentation
                // for ActivityCompat#requestPermissions for more details.
                return;
            }
            startActivity(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE));
        } else {
            startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS));
        }
    }

    private void playSymptomTone(String symptom) {
        stopTone();

        if (!isBluetoothA2dpOn()) {
            new AlertDialog.Builder(this)
                    .setTitle("Bluetooth Not Connected")
                    .setMessage("Bluetooth A2DP is not active. Please connect to your abduction speaker before playing.")
                    .setPositiveButton("Go to Settings", (dialog, which) -> {
                        startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS));
                    })
                    .setNegativeButton("Cancel", null)
                    .show();
            return;
        }

        double freqHz;
        switch (symptom) {
            case "Dyskinesia":
                freqHz = 128.0;
                break;
            case "Bradykinesia":
                freqHz = 40.0;
                break;
            case "Rigidity":
                freqHz = 60.0;
                break;
            default:
                Toast.makeText(this, "Select a valid symptom", Toast.LENGTH_SHORT).show();
                return;
        }

        isPlaying = true;

        audioThread = new Thread(() -> {
            int sampleRate = 44100;
            int bufferSize = AudioTrack.getMinBufferSize(sampleRate,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT);

            AudioTrack audioTrack = new AudioTrack(
                    AudioManager.STREAM_MUSIC,
                    sampleRate,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferSize,
                    AudioTrack.MODE_STREAM
            );

            short[] buffer = new short[bufferSize];
            double twopi = 2 * Math.PI;
            double phase = 0.0;

            audioTrack.play();

            while (isPlaying) {
                for (int i = 0; i < buffer.length; i++) {
                    buffer[i] = (short) (Math.sin(phase) * Short.MAX_VALUE);
                    phase += twopi * freqHz / sampleRate;
                    if (phase >= twopi) phase -= twopi;
                }
                audioTrack.write(buffer, 0, buffer.length);
            }

            audioTrack.stop();
            audioTrack.release();
        });

        audioThread.start();
    }

    private void stopTone() {
        isPlaying = false;
        if (audioThread != null && audioThread.isAlive()) {
            try {
                audioThread.join();
            } catch (InterruptedException e) {
                e.printStackTrace();
            }
        }
    }

    private boolean isBluetoothA2dpOn() {
        AudioManager audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        return audioManager != null && audioManager.isBluetoothA2dpOn();
    }

    private void startBluetoothStatusChecker() {
        statusChecker = new Runnable() {
            @Override
            public void run() {
                updateBluetoothStatus();
                statusHandler.postDelayed(this, 2000); // every 2 seconds
            }
        };
        statusHandler.post(statusChecker);
    }

    private void updateBluetoothStatus() {
        AudioManager audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        boolean isA2dpOn = audioManager != null && audioManager.isBluetoothA2dpOn();

        runOnUiThread(() -> {
            if (isA2dpOn) {
                bluetoothStatusText.setText("Bluetooth Status: Connected");
                bluetoothStatusText.setTextColor(Color.parseColor("#388E3C")); // Green
            } else {
                bluetoothStatusText.setText("Bluetooth Status: Not Connected");
                bluetoothStatusText.setTextColor(Color.parseColor("#D32F2F")); // Red
            }
        });
    }
    private void showQuestionnaireDialog(LinearLayout resultLayout, TextView vibDurText, TextView vibPauseText) {
        String[] questions = {
                "Do you experience tremors frequently?",
                "Do you prefer shorter bursts of vibration?",
                "Do long pauses between signals help you more?"
        };

        boolean[] answers = new boolean[questions.length];

        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle("Answer these questions:");

        builder.setMultiChoiceItems(questions, null, (dialog, which, isChecked) -> {
            answers[which] = isChecked;
        });

        builder.setPositiveButton("Generate", (dialog, which) -> {
            int durationMs = 50; // base
            int pauseMs = 500;

            if (answers[0]) durationMs += 30;  // more tremors → stronger
            if (answers[1]) durationMs -= 20;  // shorter bursts
            if (answers[2]) pauseMs += 200;    // longer rest

            durationMs = Math.max(durationMs, 10); // minimums
            pauseMs = Math.max(pauseMs, 100);

            vibDurText.setText("Duration: " + durationMs + "ms");
            vibPauseText.setText("Pause: " + pauseMs + "ms");
            resultLayout.setVisibility(View.VISIBLE);
        });

        builder.setNegativeButton("Cancel", null);
        builder.show();
    }


    @Override
    protected void onDestroy() {
        super.onDestroy();
        stopTone();
        statusHandler.removeCallbacks(statusChecker);
    }
}
