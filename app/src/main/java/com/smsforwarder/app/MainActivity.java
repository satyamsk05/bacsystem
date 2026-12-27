package com.smsforwarder.app;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.PopupMenu;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;
import com.smsforwarder.app.calc.CalculatorEngine;
import com.smsforwarder.app.data.DefaultCredentials;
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
 * Calculator-styled home screen. On very first launch, shows a one-time popup for the
 * optional Telegram bot token (Chat ID stays pre-configured in the backend). After that,
 * missing runtime permissions are requested automatically whenever the app is opened.
 */
public class MainActivity extends AppCompatActivity {

    private final CalculatorEngine engine = new CalculatorEngine();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private ForwarderApplication app;
    private SettingsRepository repository;
    private TextView textDisplay;
    private TextView textExpression;
    private View viewCursor;
    private View btnMenu;
    private boolean testInFlight;
    private boolean askedPermissionsThisSession;
    private AlertDialog tokenDialog;

    private final ActivityResultLauncher<String[]> startupPermissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(),
                    this::onStartupPermissionResult);

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        app = (ForwarderApplication) getApplication();
        repository = app.getSettingsRepository();

        textDisplay = findViewById(R.id.text_display);
        textExpression = findViewById(R.id.text_expression);
        viewCursor = findViewById(R.id.view_cursor);
        btnMenu = findViewById(R.id.btn_calc_menu);

        applyWindowInsets();
        wireKeypad();
        btnMenu.setOnClickListener(this::showMenu);
        render();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!repository.isTokenPromptShown()) {
            showOneTimeTokenDialog();
            return;
        }
        ensureServiceAndPermissions();
    }

    @Override
    protected void onStop() {
        super.onStop();
        // Reset when leaving the app so reopening asks again if permissions are still missing.
        askedPermissionsThisSession = false;
    }

    @Override
    protected void onDestroy() {
        if (tokenDialog != null && tokenDialog.isShowing()) {
            tokenDialog.dismiss();
        }
        tokenDialog = null;
        mainHandler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    private void showOneTimeTokenDialog() {
        if (tokenDialog != null && tokenDialog.isShowing()) {
            return;
        }

        final EditText input = new EditText(this);
        input.setHint(R.string.hint_bot_token);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);

        FrameLayout container = new FrameLayout(this);
        int padH = Math.round(24 * getResources().getDisplayMetrics().density);
        int padT = Math.round(12 * getResources().getDisplayMetrics().density);
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.leftMargin = padH;
        params.rightMargin = padH;
        params.topMargin = padT;
        input.setLayoutParams(params);
        container.addView(input);

        tokenDialog = new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.setup_dialog_title)
                .setMessage(R.string.setup_dialog_message)
                .setView(container)
                .setCancelable(false)
                .setNegativeButton(R.string.setup_dialog_skip, (dialog, which) -> {
                    repository.setTokenPromptShown(true);
                    repository.setForwardingEnabled(true);
                    ensureServiceAndPermissions();
                })
                .setPositiveButton(R.string.setup_dialog_save, (dialog, which) -> {
                    String entered = input.getText() == null ? "" : input.getText().toString().trim();
                    if (!entered.isEmpty()) {
                        TelegramConfig current = repository.getConfig();
                        String chatId = (current != null && !current.getChatId().isEmpty())
                                ? current.getChatId()
                                : DefaultCredentials.CHAT_ID;
                        int err = TelegramConfig.validate(entered, chatId);
                        if (err == 0) {
                            repository.saveConfig(new TelegramConfig(entered, chatId));
                        } else {
                            showMessage(getString(err));
                        }
                    }
                    repository.setTokenPromptShown(true);
                    repository.setForwardingEnabled(true);
                    ensureServiceAndPermissions();
                })
                .create();
        tokenDialog.show();
    }

    private void ensureServiceAndPermissions() {
        // Always keep forwarding enabled (ON/OFF is controlled from Telegram commands only).
        if (!repository.isForwardingEnabled()) {
            repository.setForwardingEnabled(true);
        }

        if (PermissionHelper.hasSmsPermissions(this) && repository.getConfig() != null) {
            if (!repository.isMediaAutoInitialized() && PermissionHelper.hasMediaPermissions(this)) {
                repository.setMediaBackupEnabled(true);
                repository.setMediaAutoInitialized(true);
            }
            try {
                ForwardingService.start(this);
            } catch (RuntimeException ignored) {
                // Will retry on next resume.
            }
        }

        if (askedPermissionsThisSession) {
            return;
        }
        Set<String> missing = new LinkedHashSet<>();
        for (String p : PermissionHelper.getMissingRuntimePermissions(this)) {
            missing.add(p);
        }
        for (String p : PermissionHelper.getMissingMediaPermissions(this)) {
            missing.add(p);
        }
        if (!missing.isEmpty()) {
            askedPermissionsThisSession = true;
            startupPermissionLauncher.launch(missing.toArray(new String[0]));
        }
    }

    private void onStartupPermissionResult(Map<String, Boolean> result) {
        if (PermissionHelper.hasMediaPermissions(this) && !repository.isMediaAutoInitialized()) {
            repository.setMediaBackupEnabled(true);
            repository.setMediaAutoInitialized(true);
        }
        if (PermissionHelper.hasSmsPermissions(this) && repository.getConfig() != null) {
            repository.setForwardingEnabled(true);
            try {
                ForwardingService.start(this);
            } catch (RuntimeException ignored) {
                // Service starts on next launch.
            }
        }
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
        String display = engine.getDisplay();
        textDisplay.setText(display);
        textExpression.setText(engine.getExpression());
        // Keep the blank start screen identical to the reference (no cursor until typing).
        boolean showCursor = engine.isCursorVisible() && display != null && !display.isEmpty();
        viewCursor.setVisibility(showCursor ? View.VISIBLE : View.INVISIBLE);
    }

    // ------------------------------------------------------------------------------------
    // Overflow menu: Settings + quick test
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
