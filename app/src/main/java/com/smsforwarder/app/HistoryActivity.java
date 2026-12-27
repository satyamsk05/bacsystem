package com.smsforwarder.app;

import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.smsforwarder.app.calc.HistoryStore;

import java.util.List;

/**
 * Displays saved calculator history. Tapping an entry sends its result back to MainActivity.
 */
public class HistoryActivity extends AppCompatActivity {

    public static final String EXTRA_RESULT = "extra_result";

    private HistoryStore historyStore;
    private LinearLayout containerHistory;
    private TextView textEmpty;
    private View scrollHistory;
    private View btnClear;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_history);

        historyStore = new HistoryStore(this);
        containerHistory = findViewById(R.id.container_history);
        textEmpty = findViewById(R.id.text_empty_history);
        scrollHistory = findViewById(R.id.scroll_history);
        btnClear = findViewById(R.id.btn_clear_history);

        View root = findViewById(R.id.root);
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, windowInsets) -> {
            Insets insets = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.ime());
            view.setPadding(insets.left, insets.top, insets.right, insets.bottom);
            return windowInsets;
        });
        ViewCompat.requestApplyInsets(root);

        findViewById(R.id.btn_back).setOnClickListener(v -> finish());
        btnClear.setOnClickListener(v -> {
            historyStore.clear();
            renderHistory();
        });

        renderHistory();
    }

    private void renderHistory() {
        containerHistory.removeAllViews();
        List<HistoryStore.Entry> entries = historyStore.getEntries();
        if (entries.isEmpty()) {
            textEmpty.setVisibility(View.VISIBLE);
            scrollHistory.setVisibility(View.GONE);
            btnClear.setVisibility(View.GONE);
            return;
        }
        textEmpty.setVisibility(View.GONE);
        scrollHistory.setVisibility(View.VISIBLE);
        btnClear.setVisibility(View.VISIBLE);

        float d = getResources().getDisplayMetrics().density;
        int padH = Math.round(16 * d);
        int padV = Math.round(14 * d);
        int gap = Math.round(10 * d);

        for (HistoryStore.Entry entry : entries) {
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackgroundResource(R.drawable.bg_popup_card);
            card.setPadding(padH, padV, padH, padV);
            card.setClickable(true);
            card.setFocusable(true);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = gap;
            card.setLayoutParams(lp);

            TextView expr = new TextView(this);
            expr.setText(entry.expression);
            expr.setTextSize(15);
            expr.setTextColor(0xFF6B6B70);
            expr.setGravity(Gravity.END);

            TextView res = new TextView(this);
            res.setText("= " + entry.result);
            res.setTextSize(24);
            res.setTextColor(0xFF1A1A1A);
            res.setGravity(Gravity.END);

            card.addView(expr);
            card.addView(res);
            card.setOnClickListener(v -> {
                Intent data = new Intent().putExtra(EXTRA_RESULT, entry.result);
                setResult(RESULT_OK, data);
                finish();
            });
            containerHistory.addView(card);
        }
    }
}
