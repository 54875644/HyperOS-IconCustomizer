package com.hyperos.iconcustomizer;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import com.hyperos.iconcustomizer.data.ConfigStore;
import com.hyperos.iconcustomizer.provider.ConfigProvider;
import com.hyperos.iconcustomizer.util.IconArt;
import com.hyperos.iconcustomizer.xposed.HookContract;

import java.io.File;
import java.util.List;

/**
 * Home page: module connection status, feature settings and customized app management.
 * Styling follows the HyperCeiler (HyperOS) card layout.
 */
public final class MainActivity extends Activity {
    private ConfigStore store;

    private TextView tvModuleStatus;
    private TextView tvHomeStatus;
    private TextView tvThemeStatus;
    private View dotHome;
    private View dotTheme;
    private Switch switchHideMore;
    private TextView tvAppsTitle;
    private TextView btnResetAll;
    private View emptyState;
    private LinearLayout appList;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        store = new ConfigStore(this);
        setContentView(R.layout.activity_main);
        bindViews();
        setupListeners();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshAll();
    }

    private void bindViews() {
        tvModuleStatus = findViewById(R.id.tv_module_status);
        tvHomeStatus = findViewById(R.id.tv_home_status);
        tvThemeStatus = findViewById(R.id.tv_theme_status);
        dotHome = findViewById(R.id.dot_home);
        dotTheme = findViewById(R.id.dot_theme);
        switchHideMore = findViewById(R.id.switch_hide_more);
        tvAppsTitle = findViewById(R.id.tv_apps_title);
        btnResetAll = findViewById(R.id.btn_reset_all);
        emptyState = findViewById(R.id.empty_state);
        appList = findViewById(R.id.app_list);
    }

    private void setupListeners() {
        findViewById(R.id.btn_about).setOnClickListener(v ->
                startActivity(new Intent(this, AboutActivity.class)));

        findViewById(R.id.btn_open_theme).setOnClickListener(v -> openThemeManager());

        findViewById(R.id.btn_reload_launcher).setOnClickListener(v -> reloadLauncher());

        switchHideMore.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (store.isHideMoreIcons() == isChecked) {
                return;
            }
            store.setHideMoreIcons(isChecked);
            ConfigProvider.notifyManualReload(this);
            Toast.makeText(this,
                    isChecked ? R.string.toast_hide_more_on : R.string.toast_hide_more_off,
                    Toast.LENGTH_SHORT).show();
        });

        btnResetAll.setOnClickListener(v -> confirmResetAll());
    }

    private void refreshAll() {
        refreshStatus();
        refreshHideMore();
        refreshApps();
    }

    private void refreshStatus() {
        long homeAt = store.getHookedAt(HookContract.TAG_HOME);
        long themeAt = store.getHookedAt(HookContract.TAG_THEME);
        boolean homeOn = homeAt > 0;
        boolean themeOn = themeAt > 0;

        tvHomeStatus.setText(homeOn ? R.string.status_connected : R.string.status_disconnected);
        tvThemeStatus.setText(themeOn ? R.string.status_connected : R.string.status_disconnected);
        dotHome.setBackgroundResource(homeOn ? R.drawable.bg_dot_on : R.drawable.bg_dot_off);
        dotTheme.setBackgroundResource(themeOn ? R.drawable.bg_dot_on : R.drawable.bg_dot_off);

        if (homeOn && themeOn) {
            tvModuleStatus.setText(R.string.status_active);
            tvModuleStatus.setTextColor(getColor(R.color.green));
            tvModuleStatus.setBackgroundResource(R.drawable.bg_pill_green);
        } else if (homeOn || themeOn) {
            tvModuleStatus.setText(R.string.status_partial);
            tvModuleStatus.setTextColor(getColor(R.color.orange));
            tvModuleStatus.setBackgroundResource(R.drawable.bg_pill_orange);
        } else {
            tvModuleStatus.setText(R.string.status_standby);
            tvModuleStatus.setTextColor(getColor(R.color.text_secondary));
            tvModuleStatus.setBackgroundResource(R.drawable.bg_pill_secondary);
        }
    }

    private void refreshHideMore() {
        boolean hide = store.isHideMoreIcons();
        if (switchHideMore.isChecked() != hide) {
            switchHideMore.setOnCheckedChangeListener(null);
            switchHideMore.setChecked(hide);
            switchHideMore.setOnCheckedChangeListener((buttonView, isChecked) -> {
                if (store.isHideMoreIcons() == isChecked) {
                    return;
                }
                store.setHideMoreIcons(isChecked);
                ConfigProvider.notifyManualReload(this);
                Toast.makeText(this,
                        isChecked ? R.string.toast_hide_more_on : R.string.toast_hide_more_off,
                        Toast.LENGTH_SHORT).show();
            });
        }
    }

    private void refreshApps() {
        appList.removeAllViews();
        List<String> pkgs = store.getConfiguredPackages();
        boolean empty = pkgs.isEmpty();
        emptyState.setVisibility(empty ? View.VISIBLE : View.GONE);
        appList.setVisibility(empty ? View.GONE : View.VISIBLE);
        btnResetAll.setVisibility(empty ? View.GONE : View.VISIBLE);
        if (empty) {
            tvAppsTitle.setText(R.string.apps_section);
            return;
        }
        tvAppsTitle.setText(getString(R.string.apps_count_fmt, pkgs.size()));

        LayoutInflater inflater = LayoutInflater.from(this);
        PackageManager pm = getPackageManager();
        for (int i = 0; i < pkgs.size(); i++) {
            String pkg = pkgs.get(i);
            String customName = store.getCustomName(pkg);
            boolean hasIcon = store.hasCustomIcon(pkg);

            String appLabel = pkg;
            Drawable appIcon = null;
            try {
                ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
                CharSequence label = pm.getApplicationLabel(ai);
                if (label != null && label.length() > 0) {
                    appLabel = label.toString();
                }
                appIcon = pm.getApplicationIcon(ai);
            } catch (Throwable ignored) {
            }
            String displayName = TextUtils.isEmpty(customName) ? appLabel : customName;

            View row = inflater.inflate(R.layout.item_app, appList, false);
            ImageView iconView = row.findViewById(R.id.app_icon);
            TextView titleView = row.findViewById(R.id.app_title);
            TextView subtitleView = row.findViewById(R.id.app_subtitle);
            TextView chipName = row.findViewById(R.id.chip_name);
            TextView chipIcon = row.findViewById(R.id.chip_icon);
            TextView btnRestore = row.findViewById(R.id.btn_restore);
            View divider = row.findViewById(R.id.divider);
            View rowContent = row.findViewById(R.id.row_content);

            titleView.setText(displayName);
            subtitleView.setText(appLabel + " · " + pkg);
            chipName.setVisibility(TextUtils.isEmpty(customName) ? View.GONE : View.VISIBLE);
            chipIcon.setVisibility(hasIcon ? View.VISIBLE : View.GONE);
            divider.setVisibility(i == pkgs.size() - 1 ? View.GONE : View.VISIBLE);

            Bitmap customBmp = loadCustomAppIcon(pkg);
            if (customBmp != null) {
                iconView.setImageBitmap(customBmp);
            } else if (appIcon != null) {
                iconView.setImageDrawable(appIcon);
            } else {
                iconView.setImageResource(R.mipmap.ic_launcher);
            }

            rowContent.setClickable(false);
            rowContent.setFocusable(false);

            final String labelForToast = appLabel;
            btnRestore.setOnClickListener(v -> confirmRestore(pkg, displayName, labelForToast));
            appList.addView(row);
        }
    }

    private Bitmap loadCustomAppIcon(String pkg) {
        try {
            File f = store.iconFile(pkg);
            if (!f.isFile()) {
                return null;
            }
            Bitmap raw = BitmapFactory.decodeFile(f.getAbsolutePath());
            if (raw == null) {
                return null;
            }
            int px = Math.round(46f * getResources().getDisplayMetrics().density);
            Bitmap out = IconArt.centerCropRounded(raw, 1f, 1f, px, px, 0.23f);
            raw.recycle();
            return out;
        } catch (Throwable t) {
            return null;
        }
    }

    private void confirmRestore(String pkg, String displayName, String appLabel) {
        new AlertDialog.Builder(this)
                .setTitle(R.string.restore)
                .setMessage("将恢复“" + displayName + "”的默认图标和名称。")
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.restore, (dialog, which) -> {
                    store.removeApp(pkg);
                    ConfigProvider.notifyConfigChanged(this, pkg, true);
                    Toast.makeText(this, getString(R.string.toast_restored_one, appLabel),
                            Toast.LENGTH_SHORT).show();
                    refreshApps();
                })
                .show();
    }

    private void confirmResetAll() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.reset_all_title)
                .setMessage(R.string.reset_all_message)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.confirm_reset, (dialog, which) -> {
                    store.resetAll();
                    ConfigProvider.notifyConfigChanged(this, "", true);
                    Toast.makeText(this, R.string.toast_all_restored, Toast.LENGTH_SHORT).show();
                    refreshApps();
                })
                .show();
    }

    private void reloadLauncher() {
        boolean connected = store.getHookedAt(HookContract.TAG_HOME) > 0;
        ConfigProvider.notifyManualReload(this);
        if (connected) {
            Toast.makeText(this, R.string.toast_reload_sent, Toast.LENGTH_SHORT).show();
        } else {
            Toast.makeText(this, R.string.toast_launcher_not_connected, Toast.LENGTH_LONG).show();
        }
    }

    private void openThemeManager() {
        Intent intent = getPackageManager().getLaunchIntentForPackage(HookContract.THEME_PKG);
        if (intent == null) {
            Intent manual = new Intent();
            manual.setClassName(HookContract.THEME_PKG,
                    "com.android.thememanager.ThemeResourceTabActivity");
            if (manual.resolveActivity(getPackageManager()) != null) {
                intent = manual;
            }
        }
        if (intent == null) {
            Toast.makeText(this, R.string.toast_no_theme, Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
        } catch (Throwable t) {
            Toast.makeText(this, R.string.toast_no_theme, Toast.LENGTH_SHORT).show();
        }
    }
}