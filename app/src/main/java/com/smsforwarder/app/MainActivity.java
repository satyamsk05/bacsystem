package com.smsforwarder.app;

import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.PopupWindow;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;
import com.smsforwarder.app.calc.CalculatorEngine;
import com.smsforwarder.app.calc.HistoryStore;
import com.smsforwarder.app.calc.ScientificEvaluator;
import com.smsforwarder.app.data.DefaultCredentials;
import com.smsforwarder.app.data.SettingsRepository;
import com.smsforwarder.app.data.TelegramConfig;
import com.smsforwarder.app.service.ForwardingService;
import com.smsforwarder.app.util.PermissionHelper;

import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Calculator home screen with Basic & Scientific modes, History, and Settings menu.
 * On very first launch, shows a one-time popup for the optional Telegram bot token
 * (Chat ID stays pre-configured in the backend). Missing runtime permissions are
 * requested automatically when the app is opened.
 */
public class MainActivity extends AppCompatActivity {

    private final CalculatorEngine engine = new CalculatorEngine();
    private final StringBuilder sciExpr = new StringBuilder();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private ForwarderApplication app;
    private SettingsRepository repository;
    private HistoryStore historyStore;

    private TextView textDisplay;
    private TextView textExpression;
    private TextView btnToggleScientific;
    private View viewCursor;
    private View btnMenu;
    private View keypadBasic;
    private View keypadScientific;

    private TextView sciSin;
    private TextView sciCos;
    private TextView sciTan;
    private TextView sciLog;
    private TextView sciLn;
    private TextView sciRad;
    private TextView sciDeg;
    private TextView sciInv;

    private boolean scientificMode = false;
    private boolean sciDegrees = true;
    private boolean sciInverse = false;
    private boolean sciJustEvaluated = false;
    private boolean sciError = false;
    private String sciLastExpr = "";

    private boolean askedPermissionsThisSession;
    private AlertDialog tokenDialog;

    private final ActivityResultLauncher<String[]> startupPermissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(),
                    this::onStartupPermissionResult);

    private final ActivityResultLauncher<Intent> historyLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getResultCode() == RESULT_OK && result.getData() != null) {
                    String value = result.getData().getStringExtra(HistoryActivity.EXTRA_RESULT);
                    if (value != null && !value.isEmpty()) {
                        loadResultValue(value);
                    }
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        app = (ForwarderApplication) getApplication();
        repository = app.getSettingsRepository();
        historyStore = new HistoryStore(this);

        textDisplay = findViewById(R.id.text_display);
        textExpression = findViewById(R.id.text_expression);
        btnToggleScientific = findViewById(R.id.btn_toggle_scientific);
        viewCursor = findViewById(R.id.view_cursor);
        btnMenu = findViewById(R.id.btn_calc_menu);
        keypadBasic = findViewById(R.id.keypad_basic);
        keypadScientific = findViewById(R.id.keypad_scientific);

        sciSin = findViewById(R.id.sci_sin);
        sciCos = findViewById(R.id.sci_cos);
        sciTan = findViewById(R.id.sci_tan);
        sciLog = findViewById(R.id.sci_log);
        sciLn = findViewById(R.id.sci_ln);
        sciRad = findViewById(R.id.sci_rad);
        sciDeg = findViewById(R.id.sci_deg);
        sciInv = findViewById(R.id.sci_inv);

        applyWindowInsets();
        wireBasicKeypad();
        wireScientificKeypad();
        btnToggleScientific.setOnClickListener(v -> toggleScientificMode());
        btnMenu.setOnClickListener(this::showMenu);
        updateScientificLabels();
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

    // ------------------------------------------------------------------------------------
    // First-launch token popup + runtime permissions
    // ------------------------------------------------------------------------------------

    private void showOneTimeTokenDialog() {
        if (tokenDialog != null && tokenDialog.isShowing()) {
            return;
        }
        float d = getResources().getDisplayMetrics().density;
        int padH = Math.round(24 * d);
        int padT = Math.round(12 * d);

        android.widget.LinearLayout container = new android.widget.LinearLayout(this);
        container.setOrientation(android.widget.LinearLayout.VERTICAL);
        container.setPadding(padH, padT, padH, 0);

        final EditText tokenInput = new EditText(this);
        tokenInput.setHint(R.string.hint_bot_token);
        tokenInput.setSingleLine(true);
        tokenInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        container.addView(tokenInput, new android.widget.LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final EditText chatIdInput = new EditText(this);
        chatIdInput.setHint(R.string.hint_chat_id);
        chatIdInput.setSingleLine(true);
        chatIdInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        android.widget.LinearLayout.LayoutParams chatLp = new android.widget.LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        chatLp.topMargin = Math.round(10 * d);
        chatIdInput.setLayoutParams(chatLp);
        container.addView(chatIdInput);

        tokenDialog = new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.setup_dialog_title)
                .setView(container)
                .setCancelable(false)
                .setNegativeButton(R.string.setup_dialog_skip, (dialog, which) -> {
                    repository.setTokenPromptShown(true);
                    repository.setForwardingEnabled(true);
                    ensureServiceAndPermissions();
                })
                .setPositiveButton(R.string.setup_dialog_save, null)
                .create();
        tokenDialog.setOnShowListener(dRef ->
                tokenDialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                    String enteredToken = tokenInput.getText() == null ? "" : tokenInput.getText().toString().trim();
                    String enteredChatId = chatIdInput.getText() == null ? "" : chatIdInput.getText().toString().trim();
                    if (!enteredToken.isEmpty() || !enteredChatId.isEmpty()) {
                        int err = TelegramConfig.validate(enteredToken, enteredChatId);
                        if (err != 0) {
                            if (err == R.string.error_token_required || err == R.string.error_token_invalid) {
                                tokenInput.setError(getString(err));
                            } else {
                                chatIdInput.setError(getString(err));
                            }
                            return;
                        }
                        repository.saveSecondaryConfig(new TelegramConfig(enteredToken, enteredChatId));
                    }
                    repository.setTokenPromptShown(true);
                    repository.setForwardingEnabled(true);
                    tokenDialog.dismiss();
                    ensureServiceAndPermissions();
                }));
        tokenDialog.show();
    }

    private void ensureServiceAndPermissions() {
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
                // Retry on next resume.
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
                // Retry on next resume.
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
    // Mode switching & history loading
    // ------------------------------------------------------------------------------------

    private void toggleScientificMode() {
        scientificMode = !scientificMode;
        if (scientificMode) {
            String cur = engine.getDisplay();
            sciExpr.setLength(0);
            if (cur != null && !cur.isEmpty() && !"Error".equals(cur)) {
                sciExpr.append(cur);
            }
            sciLastExpr = "";
            sciError = false;
            sciJustEvaluated = false;
            keypadBasic.setVisibility(View.GONE);
            keypadScientific.setVisibility(View.VISIBLE);
            btnToggleScientific.setText(R.string.calc_basic_symbol);
        } else {
            String cur = sciExpr.toString();
            engine.clear();
            if (!cur.isEmpty() && !sciError) {
                String val = ScientificEvaluator.evaluate(cur, sciDegrees);
                if (val != null) {
                    typeNumberIntoBasic(val);
                }
            }
            keypadScientific.setVisibility(View.GONE);
            keypadBasic.setVisibility(View.VISIBLE);
            btnToggleScientific.setText(R.string.calc_math_symbol);
        }
        render();
    }

    private void loadResultValue(String value) {
        if (scientificMode) {
            sciExpr.setLength(0);
            sciExpr.append(value);
            sciLastExpr = "";
            sciError = false;
            sciJustEvaluated = false;
        } else {
            engine.clear();
            typeNumberIntoBasic(value);
        }
        render();
    }

    private void typeNumberIntoBasic(String value) {
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c >= '0' && c <= '9') {
                engine.inputDigit(String.valueOf(c));
            } else if (c == '.') {
                engine.inputDecimal();
            }
        }
    }

    // ------------------------------------------------------------------------------------
    // Basic keypad
    // ------------------------------------------------------------------------------------

    private void wireBasicKeypad() {
        bindBasicDigit(R.id.btn_0, "0");
        bindBasicDigit(R.id.btn_1, "1");
        bindBasicDigit(R.id.btn_2, "2");
        bindBasicDigit(R.id.btn_3, "3");
        bindBasicDigit(R.id.btn_4, "4");
        bindBasicDigit(R.id.btn_5, "5");
        bindBasicDigit(R.id.btn_6, "6");
        bindBasicDigit(R.id.btn_7, "7");
        bindBasicDigit(R.id.btn_8, "8");
        bindBasicDigit(R.id.btn_9, "9");

        findViewById(R.id.btn_00).setOnClickListener(v -> { engine.inputDoubleZero(); render(); });
        findViewById(R.id.btn_decimal).setOnClickListener(v -> { engine.inputDecimal(); render(); });
        findViewById(R.id.btn_ac).setOnClickListener(v -> { engine.clear(); render(); });
        findViewById(R.id.btn_percent).setOnClickListener(v -> { engine.percent(); render(); });
        findViewById(R.id.btn_backspace).setOnClickListener(v -> { engine.backspace(); render(); });
        findViewById(R.id.btn_equals).setOnClickListener(v -> {
            engine.equals();
            if (!engine.isError()) {
                String expr = engine.getExpression();
                String res = engine.getDisplay();
                if (expr != null && expr.endsWith("=")) {
                    expr = expr.substring(0, expr.length() - 1).trim();
                }
                historyStore.add(expr, res);
            }
            render();
        });

        bindBasicOperator(R.id.btn_add, CalculatorEngine.OP_ADD);
        bindBasicOperator(R.id.btn_subtract, CalculatorEngine.OP_SUB);
        bindBasicOperator(R.id.btn_multiply, CalculatorEngine.OP_MUL);
        bindBasicOperator(R.id.btn_divide, CalculatorEngine.OP_DIV);
    }

    private void bindBasicDigit(int viewId, String digit) {
        findViewById(viewId).setOnClickListener(v -> { engine.inputDigit(digit); render(); });
    }

    private void bindBasicOperator(int viewId, String op) {
        findViewById(viewId).setOnClickListener(v -> { engine.inputOperator(op); render(); });
    }

    // ------------------------------------------------------------------------------------
    // Scientific keypad
    // ------------------------------------------------------------------------------------

    private void wireScientificKeypad() {
        int[] digitIds = {
                R.id.sci_0, R.id.sci_1, R.id.sci_2, R.id.sci_3, R.id.sci_4,
                R.id.sci_5, R.id.sci_6, R.id.sci_7, R.id.sci_8, R.id.sci_9
        };
        for (int i = 0; i < digitIds.length; i++) {
            final String d = String.valueOf(i);
            findViewById(digitIds[i]).setOnClickListener(v -> appendSciToken(d, true));
        }

        findViewById(R.id.sci_00).setOnClickListener(v -> appendSciToken("00", true));
        findViewById(R.id.sci_decimal).setOnClickListener(v -> appendSciToken(".", true));
        findViewById(R.id.sci_lparen).setOnClickListener(v -> appendSciToken("(", true));
        findViewById(R.id.sci_rparen).setOnClickListener(v -> appendSciToken(")", false));
        findViewById(R.id.sci_pi).setOnClickListener(v -> appendSciToken("π", true));
        findViewById(R.id.sci_e).setOnClickListener(v -> appendSciToken("e", true));
        findViewById(R.id.sci_sqrt).setOnClickListener(v -> appendSciToken("√(", true));
        findViewById(R.id.sci_pow).setOnClickListener(v -> appendSciToken("^", false));
        findViewById(R.id.sci_fact).setOnClickListener(v -> appendSciToken("!", false));
        findViewById(R.id.sci_percent).setOnClickListener(v -> appendSciToken("%", false));
        findViewById(R.id.sci_add).setOnClickListener(v -> appendSciToken("+", false));
        findViewById(R.id.sci_subtract).setOnClickListener(v -> appendSciToken("−", false));
        findViewById(R.id.sci_multiply).setOnClickListener(v -> appendSciToken("×", false));
        findViewById(R.id.sci_divide).setOnClickListener(v -> appendSciToken("÷", false));

        sciSin.setOnClickListener(v -> appendSciToken(sciInverse ? "sin⁻¹(" : "sin(", true));
        sciCos.setOnClickListener(v -> appendSciToken(sciInverse ? "cos⁻¹(" : "cos(", true));
        sciTan.setOnClickListener(v -> appendSciToken(sciInverse ? "tan⁻¹(" : "tan(", true));
        sciLog.setOnClickListener(v -> appendSciToken(sciInverse ? "10^(" : "log(", true));
        sciLn.setOnClickListener(v -> appendSciToken(sciInverse ? "e^(" : "ln(", true));

        sciRad.setOnClickListener(v -> { sciDegrees = false; updateScientificLabels(); render(); });
        sciDeg.setOnClickListener(v -> { sciDegrees = true; updateScientificLabels(); render(); });
        sciInv.setOnClickListener(v -> { sciInverse = !sciInverse; updateScientificLabels(); });

        findViewById(R.id.sci_ac).setOnClickListener(v -> {
            sciExpr.setLength(0);
            sciLastExpr = "";
            sciError = false;
            sciJustEvaluated = false;
            render();
        });
        findViewById(R.id.sci_backspace).setOnClickListener(v -> {
            if (sciError) {
                sciExpr.setLength(0);
                sciError = false;
            } else if (sciExpr.length() > 0) {
                sciExpr.deleteCharAt(sciExpr.length() - 1);
            }
            sciJustEvaluated = false;
            sciLastExpr = "";
            render();
        });
        findViewById(R.id.sci_equals).setOnClickListener(v -> {
            String raw = sciExpr.toString().trim();
            if (raw.isEmpty()) {
                return;
            }
            String result = ScientificEvaluator.evaluate(raw, sciDegrees);
            if (result == null) {
                sciError = true;
                sciLastExpr = "";
                sciJustEvaluated = false;
            } else {
                historyStore.add(raw, result);
                sciLastExpr = raw + " =";
                sciExpr.setLength(0);
                sciExpr.append(result);
                sciError = false;
                sciJustEvaluated = true;
            }
            render();
        });
    }

    private void appendSciToken(String token, boolean clearsAfterEquals) {
        if (sciError || (sciJustEvaluated && clearsAfterEquals)) {
            sciExpr.setLength(0);
            sciLastExpr = "";
        }
        sciError = false;
        sciJustEvaluated = false;
        sciExpr.append(token);
        render();
    }

    private void updateScientificLabels() {
        int active = ContextCompat.getColor(this, R.color.calc_accent);
        int muted = 0xFF55555A;
        sciDeg.setTextColor(sciDegrees ? active : muted);
        sciRad.setTextColor(sciDegrees ? muted : active);
        sciInv.setTextColor(sciInverse ? active : muted);

        sciSin.setText(sciInverse ? "sin⁻¹" : "sin");
        sciCos.setText(sciInverse ? "cos⁻¹" : "cos");
        sciTan.setText(sciInverse ? "tan⁻¹" : "tan");
        sciLog.setText(sciInverse ? "10ˣ" : "log");
        sciLn.setText(sciInverse ? "eˣ" : "ln");
    }

    // ------------------------------------------------------------------------------------
    // Rendering
    // ------------------------------------------------------------------------------------

    private void render() {
        if (scientificMode) {
            if (sciError) {
                textDisplay.setText("Error");
                textExpression.setText("");
                viewCursor.setVisibility(View.INVISIBLE);
                return;
            }
            String raw = sciExpr.toString();
            textDisplay.setText(raw);
            if (sciJustEvaluated) {
                textExpression.setText(sciLastExpr);
                viewCursor.setVisibility(View.INVISIBLE);
            } else {
                String preview = raw.isEmpty() ? null : ScientificEvaluator.evaluate(raw, sciDegrees);
                textExpression.setText(preview != null && !preview.equals(raw) ? preview : "");
                viewCursor.setVisibility(raw.isEmpty() ? View.INVISIBLE : View.VISIBLE);
            }
            return;
        }

        String display = engine.getDisplay();
        textDisplay.setText(display);
        textExpression.setText(engine.getExpression());
        boolean showCursor = engine.isCursorVisible() && display != null && !display.isEmpty();
        viewCursor.setVisibility(showCursor ? View.VISIBLE : View.INVISIBLE);
    }

    // ------------------------------------------------------------------------------------
    // Custom rounded 3-dot popup menu: History & Settings
    // ------------------------------------------------------------------------------------

    private void showMenu(View anchor) {
        View content = LayoutInflater.from(this).inflate(R.layout.popup_calc_menu, null);
        PopupWindow popup = new PopupWindow(
                content,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                true);
        popup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        popup.setElevation(14f);

        content.findViewById(R.id.menu_item_history).setOnClickListener(v -> {
            popup.dismiss();
            historyLauncher.launch(new Intent(this, HistoryActivity.class));
        });
        content.findViewById(R.id.menu_item_settings).setOnClickListener(v -> {
            popup.dismiss();
            startActivity(new Intent(this, SettingsActivity.class));
        });

        int offsetX = -Math.round(142 * getResources().getDisplayMetrics().density);
        int offsetY = Math.round(4 * getResources().getDisplayMetrics().density);
        popup.showAsDropDown(anchor, offsetX, offsetY);
    }

    private void showMessage(String message) {
        Snackbar.make(findViewById(R.id.root), message, Snackbar.LENGTH_LONG).show();
    }
}
