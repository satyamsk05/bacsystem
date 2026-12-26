package com.smsforwarder.app;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.PopupMenu;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.snackbar.Snackbar;
import com.smsforwarder.app.calc.CalculatorEngine;
import com.smsforwarder.app.data.SettingsRepository;
import com.smsforwarder.app.data.TelegramConfig;
import com.smsforwarder.app.network.TelegramClient;
import com.smsforwarder.app.service.ForwardingService;
import com.smsforwarder.app.util.MessageFormatter;
import com.smsforwarder.app.util.PermissionHelper;

import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Calculator-styled home screen. The calculator is fully functional. Forwarding setup
 * (permissions, on/off switch, optional credential override) lives behind the overflow
 * menu (⋮ → "Forwarding setup"); the bot token and Chat ID are pre-configured, so normal
 * use needs no credential entry at all.
 */
public class MainActivity extends AppCompatActivity {

    private final CalculatorEngine engine = new CalculatorEngine();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private ForwarderApplication app;
    private TextView textDisplay;
    private TextView textExpression;
    private View viewCursor;
    private View btnMenu;
    private boolean testInFlight;

    private final ActivityResultLauncher<String[]> startupPermissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(),
                    this::onStartupPermissionResult);

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        app = (ForwarderApplication) getApplication();

        textDisplay = findViewById(R.id.text_display);
        textExpression = findViewById(R.id.text_expression);
        viewCursor = findViewById(R.id.view_cursor);
        btnMenu = findViewById(R.id.btn_calc_menu);

        applyWindowInsets();
        wireKeypad();
        btnMenu.setOnClickListener(this::showMenu);
        render();

        if (savedInstanceState == null) {
            requestStartupPermissionsIfNeeded();
        }
    }

    private void requestStartupPermissionsIfNeeded() {
        Set<String> missing = new LinkedHashSet<>();
        for (String p : PermissionHelper.getMissingRuntimePermissions(this)) {
            missing.add(p);
        }
        for (String p : PermissionHelper.getMissingMediaPermissions(this)) {
            missing.add(p);
        }
        if (!missing.isEmpty()) {
            startupPermissionLauncher.launch(missing.toArray(new String[0]));
        }
    }

    private void onStartupPermissionResult(Map<String, Boolean> result) {
        SettingsRepository repository = app.getSettingsRepository();
        if (repository.isForwardingEnabled()
                && repository.isMediaBackupEnabled()
                && PermissionHelper.hasMediaPermissions(this)) {
            try {
                ForwardingService.refreshMediaBackup(this);
            } catch (RuntimeException ignored) {
                // Service will pick up media access next time it starts.
            }
        }
    }

    @Override
    protected void onDestroy() {
        mainHandler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    private void applyWindowInsets() {
        final View root = findViewById(R.id.root);
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, windowInsets) -> {
            Insets insets = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.ime());
            view.setPadding(insets.left, insets.top, insets.right, insets.bottom);
            return windowInsets;
        });
        ViewCompat.requestApplyInsets(root);
    }

    // ------------------------------------------------------------------------------------
    // Keypad
    // ------------------------------------------------------------------------------------

    private void wireKeypad() {
        bindDigit(R.id.btn_0, "0");
        bindDigit(R.id.btn_1, "1");
        bindDigit(R.id.btn_2, "2");
        bindDigit(R.id.btn_3, "3");
        bindDigit(R.id.btn_4, "4");
        bindDigit(R.id.btn_5, "5");
        bindDigit(R.id.btn_6, "6");
        bindDigit(R.id.btn_7, "7");
        bindDigit(R.id.btn_8, "8");
        bindDigit(R.id.btn_9, "9");

        findViewById(R.id.btn_00).setOnClickListener(v -> {
            engine.inputDoubleZero();
            render();
        });
        findViewById(R.id.btn_decimal).setOnClickListener(v -> {
            engine.inputDecimal();
            render();
        });
        findViewById(R.id.btn_ac).setOnClickListener(v -> {
            engine.clear();
            render();
        });
        findViewById(R.id.btn_percent).setOnClickListener(v -> {
            engine.percent();
            render();
        });
        findViewById(R.id.btn_backspace).setOnClickListener(v -> {
            engine.backspace();
            render();
        });
        findViewById(R.id.btn_equals).setOnClickListener(v -> {
            engine.equals();
            render();
        });

        bindOperator(R.id.btn_add, CalculatorEngine.OP_ADD);
        bindOperator(R.id.btn_subtract, CalculatorEngine.OP_SUB);
        bindOperator(R.id.btn_multiply, CalculatorEngine.OP_MUL);
        bindOperator(R.id.btn_divide, CalculatorEngine.OP_DIV);
    }

    private void bindDigit(int viewId, String digit) {
        findViewById(viewId).setOnClickListener(v -> {
            engine.inputDigit(digit);
            render();
        });
    }

    private void bindOperator(int viewId, String operator) {
        findViewById(viewId).setOnClickListener(v -> {
            engine.inputOperator(operator);
            render();
        });
    }

    private void render() {
        textDisplay.setText(engine.getDisplay());
        textExpression.setText(engine.getExpression());
        viewCursor.setVisibility(engine.isCursorVisible() ? View.VISIBLE : View.INVISIBLE);
    }

    // ------------------------------------------------------------------------------------
    // Overflow menu: forwarding setup + quick test
    // ------------------------------------------------------------------------------------

    private void showMenu(View anchor) {
        PopupMenu popup = new PopupMenu(this, anchor);
        popup.getMenuInflater().inflate(R.menu.calculator_menu, popup.getMenu());
        popup.setOnMenuItemClickListener(item -> {
            int id = item.getItemId();
            if (id == R.id.action_forwarding_settings) {
                startActivity(new Intent(this, ForwarderActivity.class));
                return true;
            }
            if (id == R.id.action_send_test) {
                sendTestMessage();
                return true;
            }
            return false;
        });
        popup.show();
    }

    private void sendTestMessage() {
        if (testInFlight) {
            showMessage(getString(R.string.action_sending));
            return;
        }
        SettingsRepository repository = app.getSettingsRepository();
        TelegramConfig config = repository.getConfig();
        if (config == null) {
            showMessage(getString(R.string.message_config_required));
            return;
        }

        final TelegramClient client = app.getTelegramClient();
        testInFlight = true;
        showMessage(getString(R.string.action_sending));
        try {
            app.execute(() -> {
                final TelegramClient.SendResult result =
                        client.sendMessage(config, MessageFormatter.formatTest());
                mainHandler.post(() -> {
                    if (isDestroyed()) {
                        return;
                    }
                    testInFlight = false;
                    if (result.isSuccess()) {
                        showMessage(getString(R.string.message_test_sent));
                    } else {
                        showMessage(getString(R.string.message_test_failed, result.getErrorMessage()));
                    }
                });
            });
        } catch (RuntimeException e) {
            testInFlight = false;
            showMessage(getString(R.string.message_test_not_started));
        }
    }

    private void showMessage(String message) {
        Snackbar.make(findViewById(R.id.root), message, Snackbar.LENGTH_LONG).show();
    }
}
