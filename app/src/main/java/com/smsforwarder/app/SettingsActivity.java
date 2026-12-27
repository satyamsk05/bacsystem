package com.smsforwarder.app;

import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

/**
 * Clean Settings hub with clearly labeled separate rows:
 * - Backup & Sync (opens ForwarderActivity directly — never hidden inside Privacy Notice)
 * - Version
 * - About Calculator
 * - Privacy Notice (honest summary of permissions and Telegram-only network access)
 */
public class SettingsActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);

        View root = findViewById(R.id.root);
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, windowInsets) -> {
            Insets insets = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.ime());
            view.setPadding(insets.left, insets.top, insets.right, insets.bottom);
            return windowInsets;
        });
        ViewCompat.requestApplyInsets(root);

        TextView textVersion = findViewById(R.id.text_version);
        textVersion.setText(resolveVersionName());

        findViewById(R.id.btn_back).setOnClickListener(v -> finish());
        findViewById(R.id.row_backup_sync).setOnClickListener(
                v -> startActivity(new Intent(this, ForwarderActivity.class)));
        findViewById(R.id.row_about).setOnClickListener(v -> showAboutDialog());
        findViewById(R.id.row_privacy_notice).setOnClickListener(v -> showPrivacyDialog());
    }

    private String resolveVersionName() {
        try {
            PackageInfo info = getPackageManager().getPackageInfo(getPackageName(), 0);
            return info.versionName != null ? info.versionName : "1.7.0";
        } catch (PackageManager.NameNotFoundException e) {
            return "1.7.0";
        }
    }

    private void showAboutDialog() {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.settings_about)
                .setMessage(getString(R.string.about_dialog_message, resolveVersionName()))
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    private void showPrivacyDialog() {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.settings_privacy_notice)
                .setMessage(R.string.privacy_dialog_message)
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }
}
