package com.hyperos.iconcustomizer.xposed;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextUtils;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.hyperos.iconcustomizer.util.IconArt;

import io.github.libxposed.api.XposedModule;

import java.io.InputStream;
import java.io.OutputStream;
import java.util.List;
import java.util.WeakHashMap;

/**
 * UI enhancer injected into LargeIconPickerActivity / LargeIconPickerFragment of ThemeManager.
 *
 * <p>It only uses Android framework classes plus reflection: host classes (RecyclerView,
 * LargeIconPickerAdapter, etc.) are never linked directly, because the module runs in its own
 * class loader inside the ThemeManager process.</p>
 *
 * <p>Adds: "应用名称" input above "图标尺寸", a "上传本地图标" tile appended to the end of
 * "已有图标", and optional hiding of the "更多图标" recommendation block.</p>
 */
final class PickerUi {
    private static final String TAG = "IconCustomizer/Picker";
    private static final int REQ_PICK_IMAGE = 0x4943; // 'IC'
    /** Adapter view type used only for the appended "上传本地图标" tile. Native types are 0..3. */
    static final int VIEW_TYPE_UPLOAD = 0x4943;

    private static final WeakHashMap<Activity, PageState> STATES = new WeakHashMap<>();
    private static final WeakHashMap<Object, PageState> ADAPTERS = new WeakHashMap<>();
    private static volatile boolean sThemeMarked;

    private PickerUi() {
    }

    // ---------------------------------------------------------------------------------------------
    // Activity lifecycle / global hooks
    // ---------------------------------------------------------------------------------------------

    static void onActivityCreated(Activity act) {
        if (act == null) {
            return;
        }
        RemoteConfig.configure(act.getApplicationContext());
        if (!sThemeMarked) {
            sThemeMarked = true;
        }
        RemoteConfig.markHooked(act, HookContract.TAG_THEME);
    }

    static void onActivityDestroyed(Activity act) {
        PageState st;
        synchronized (STATES) {
            st = STATES.remove(act);
        }
        if (st != null) {
            synchronized (ADAPTERS) {
                if (st.adapter != null && ADAPTERS.get(st.adapter) == st) {
                    ADAPTERS.remove(st.adapter);
                }
            }
            st.release();
        }
    }

    static boolean isConfirmView(Activity act, View v) {
        if (act == null || v == null) {
            return false;
        }
        int confirmId = id(act, "confirm");
        return confirmId != 0 && v.getId() == confirmId;
    }

    static boolean isCancelView(Activity act, View v) {
        if (act == null || v == null) {
            return false;
        }
        int cancelId = id(act, "cancel");
        return cancelId != 0 && v.getId() == cancelId;
    }

    // ---------------------------------------------------------------------------------------------
    // Adapter hooks (called from ThemeHooks interceptors)
    // ---------------------------------------------------------------------------------------------

    static PageState stateForAdapter(Object adapter) {
        if (adapter == null) {
            return null;
        }
        synchronized (ADAPTERS) {
            PageState st = ADAPTERS.get(adapter);
            return st != null && st.adapter == adapter ? st : null;
        }
    }

    static void bindUploadViewHolder(PageState st, Object holder) {
        if (st == null || holder == null) {
            return;
        }
        Object itemView = Reflect.invokeNoArg(holder, "getItemView");
        if (!(itemView instanceof View)) {
            itemView = Reflect.getField(holder, "itemView");
        }
        if (!(itemView instanceof ViewGroup)) {
            return;
        }
        ViewGroup container = (ViewGroup) itemView;
        try {
            container.removeAllViews();
            View tile = buildUploadTileView(st);
            ViewGroup.LayoutParams lp = new ViewGroup.LayoutParams(
                    dp(st.activity, 88f), ViewGroup.LayoutParams.WRAP_CONTENT);
            container.addView(tile, lp);
            container.setClickable(true);
            container.setFocusable(true);
            container.setContentDescription("上传本地图标");
            container.setOnClickListener(v -> pickLocalIcon(st));
        } catch (Throwable t) {
            st.module.log(Log.WARN, TAG, "bind upload tile failed", t);
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Fragment injection
    // ---------------------------------------------------------------------------------------------

    static void inject(XposedModule module, Object fragment, View root) {
        if (root == null) {
            return;
        }
        Activity act = findActivity(root.getContext());
        if (act == null) {
            return;
        }
        RemoteConfig.configure(act.getApplicationContext());
        RemoteConfig.markHooked(act, HookContract.TAG_THEME);

        synchronized (STATES) {
            PageState old = STATES.get(act);
            if (old != null && old.root == root && old.nameEdit != null && old.nameEdit.getParent() != null) {
                old.refreshAfterReinject();
                return;
            }
        }

        Intent intent = act.getIntent();
        String pkg = intent == null ? null : intent.getStringExtra("packageName");
        if (TextUtils.isEmpty(pkg) || "null".equals(pkg)) {
            return;
        }
        if (!pkg.matches("[A-Za-z0-9._-]+")) {
            return;
        }

        LinearLayout scrollLayout = root.findViewById(id(act, "scroll_layout"));
        if (scrollLayout == null) {
            module.log(Log.WARN, TAG, "scroll_layout not found");
            return;
        }

        Bundle cfg = RemoteConfig.fetchAppConfig(act, pkg);
        String customName = cfg == null ? "" : cfg.getString(HookContract.KEY_NAME, "");
        if (customName == null) {
            customName = "";
        }
        boolean hasCustomIcon = cfg != null && cfg.getBoolean(HookContract.KEY_HAS_ICON, false);
        boolean hideMore = cfg == null || cfg.getBoolean(HookContract.KEY_HIDE_MORE, true);

        String originalName = resolveAppLabel(act, pkg);
        if (TextUtils.isEmpty(originalName)) {
            TextView pageTitle = act.findViewById(id(act, "picker_title"));
            originalName = pageTitle == null ? pkg : pageTitle.getText().toString();
        }
        String effectiveName = TextUtils.isEmpty(customName) ? originalName : customName;

        Bitmap existingIcon = null;
        if (hasCustomIcon) {
            try (InputStream in = act.getContentResolver().openInputStream(HookContract.iconUri(pkg))) {
                existingIcon = IconArt.decodeScaled(IconArt.readAll(in), 1024);
            } catch (Throwable t) {
                existingIcon = null;
            }
        }

        PageState st = new PageState(
                module, act, pkg, root, scrollLayout, originalName, effectiveName,
                existingIcon, hasCustomIcon && existingIcon != null, hideMore);

        buildNameSection(st);
        findMoreViews(st);
        st.headerView = root.findViewById(id(act, "header_view"));

        synchronized (STATES) {
            STATES.put(act, st);
        }

        setupUploadTile(st);
        st.applyHideMore();
        st.applyHeaderPreview();
    }

    private static void buildNameSection(PageState st) {
        Activity act = st.activity;
        boolean night = RemoteConfig.isNightMode(act);
        int labelColor = night ? 0xE6FFFFFF : 0xFF8C93B0;
        int inputText = night ? 0xFFFFFFFF : 0xFF111111;
        int inputHint = night ? 0x66FFFFFF : 0x66000000;
        int inputBg = night ? 0xFF363636 : 0xFFF5F5F5;

        LinearLayout container = new LinearLayout(act);
        container.setOrientation(LinearLayout.VERTICAL);
        int padH = dp(act, 28f);
        container.setPadding(padH, dp(act, 12f), padH, dp(act, 4f));
        container.setTag("ic_name_container");

        TextView label = new TextView(act);
        label.setText("应用名称");
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        label.setTextColor(labelColor);
        try {
            label.setTypeface(Typeface.create("mipro-regular", Typeface.NORMAL));
        } catch (Throwable ignored) {
        }
        container.addView(label, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        EditText edit = new EditText(act);
        edit.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f);
        edit.setTextColor(inputText);
        edit.setHintTextColor(inputHint);
        edit.setHint("输入应用名称");
        edit.setSingleLine(true);
        edit.setMaxLines(1);
        edit.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                | InputType.TYPE_TEXT_VARIATION_NORMAL);
        edit.setImeOptions(EditorInfo.IME_ACTION_DONE);
        edit.setFilters(new InputFilter[]{new InputFilter.LengthFilter(32)});
        edit.setText(st.initialEditName == null ? "" : st.initialEditName);
        edit.setSelection(edit.getText().length());
        edit.setSelectAllOnFocus(false);
        edit.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        try {
            edit.setTypeface(Typeface.create("mipro-regular", Typeface.NORMAL));
        } catch (Throwable ignored) {
        }
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setColor(inputBg);
        bg.setCornerRadius(dp(act, 14f));
        edit.setBackground(bg);
        int padE = dp(act, 16f);
        edit.setPadding(padE, dp(act, 13f), padE, dp(act, 13f));
        edit.setMinHeight(dp(act, 50f));
        edit.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                edit.clearFocus();
                hideKeyboard(act, edit);
                return true;
            }
            return false;
        });

        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        elp.topMargin = dp(act, 10f);
        container.addView(edit, elp);

        st.nameContainer = container;
        st.nameEdit = edit;
        st.scrollLayout.addView(container, 0);
    }

    private static void findMoreViews(PageState st) {
        Activity act = st.activity;
        View container = st.scrollLayout.findViewById(id(act, "recommend_list_container"));
        st.moreContainer = container;
        String moreText = null;
        int sid = act.getResources().getIdentifier("large_icon_picker_more", "string", act.getPackageName());
        if (sid != 0) {
            try {
                moreText = act.getString(sid);
            } catch (Throwable ignored) {
            }
        }
        if (TextUtils.isEmpty(moreText)) {
            moreText = "更多图标";
        }
        for (int i = 0; i < st.scrollLayout.getChildCount(); i++) {
            View child = st.scrollLayout.getChildAt(i);
            if (child instanceof TextView && moreText.contentEquals(((TextView) child).getText())) {
                st.moreTitle = child;
                break;
            }
        }
    }

    private static void setupUploadTile(PageState st) {
        View rv = st.scrollLayout.findViewById(id(st.activity, "purchased_list"));
        if (rv == null) {
            return;
        }
        st.purchasedList = rv;
        attachAdapter(st);
        if (st.adapter == null) {
            rv.post(() -> {
                if (!st.activity.isFinishing() && stateOf(st.activity) == st) {
                    attachAdapter(st);
                }
            });
        }
    }

    private static void attachAdapter(PageState st) {
        if (st.adapter != null) {
            return;
        }
        Object adapter = Reflect.invokeNoArg(st.purchasedList, "getAdapter");
        if (adapter == null) {
            return;
        }
        st.adapter = adapter;
        st.nativeCount = st.computeNativeCount();
        synchronized (ADAPTERS) {
            ADAPTERS.put(adapter, st);
        }
        // Make the RecyclerView aware that one extra item exists at the end.
        Reflect.invoke(adapter, "notifyDataSetChanged", new Class<?>[0]);
    }

    // ---------------------------------------------------------------------------------------------
    // Upload tile view
    // ---------------------------------------------------------------------------------------------

    private static View buildUploadTileView(PageState st) {
        Activity act = st.activity;
        boolean night = RemoteConfig.isNightMode(act);
        int accent = night ? 0xFF3D8BFF : 0xFF0D84FF;
        int normalText = night ? 0xE6FFFFFF : 0xFF333333;
        int cardColor = night ? 0xFF363636 : 0xFFF5F5F5;
        int dashedColor = night ? 0x66FFFFFF : 0x33000000;

        Bitmap bmp = st.pendingBitmap != null ? st.pendingBitmap : st.existingIcon;
        boolean selected = bmp != null && !bmp.isRecycled();

        LinearLayout outer = new LinearLayout(act);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setGravity(Gravity.CENTER_HORIZONTAL);
        outer.setLayoutParams(new ViewGroup.LayoutParams(dp(act, 88f), ViewGroup.LayoutParams.WRAP_CONTENT));
        outer.setContentDescription("上传本地图标");

        FrameLayout card = new FrameLayout(act);
        LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(dp(act, 74f), dp(act, 74f));
        cardLp.setMargins(dp(act, 7f), dp(act, 7f), dp(act, 7f), dp(act, 7f));
        card.setLayoutParams(cardLp);
        card.setClickable(true);
        card.setFocusable(true);
        card.setOnClickListener(v -> pickLocalIcon(st));

        GradientDrawable bg = roundedDrawable(cardColor, dp(act, 18f));
        if (selected) {
            bg.setStroke(Math.max(2, dp(act, 1.4f)), accent);
        } else {
            bg.setStroke(Math.max(1, dp(act, 1f)), dashedColor, dp(act, 5f), dp(act, 4f));
        }
        GradientDrawable mask = roundedDrawable(0xFFFFFFFF, dp(act, 18f));
        card.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33808080), bg, mask));

        ImageView image = new ImageView(act);
        image.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        if (selected) {
            int sizePx = dp(act, 74f);
            Bitmap tileBmp = IconArt.centerCropRounded(bmp, 1f, 1f, sizePx, sizePx, 0.243f);
            image.setImageBitmap(tileBmp);
            image.setVisibility(View.VISIBLE);
        } else {
            image.setVisibility(View.GONE);
        }
        card.addView(image);

        if (!selected) {
            TextView plus = new TextView(act);
            FrameLayout.LayoutParams plusLp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
            plus.setLayoutParams(plusLp);
            plus.setText("＋");
            plus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 28f);
            plus.setTextColor(accent);
            plus.setGravity(Gravity.CENTER);
            plus.setIncludeFontPadding(false);
            try {
                plus.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
            } catch (Throwable ignored) {
            }
            card.addView(plus);
        } else {
            TextView badge = new TextView(act);
            FrameLayout.LayoutParams badgeLp = new FrameLayout.LayoutParams(
                    dp(act, 18f), dp(act, 18f), Gravity.TOP | Gravity.END);
            badgeLp.setMargins(0, dp(act, 3f), dp(act, 3f), 0);
            badge.setLayoutParams(badgeLp);
            badge.setText("✓");
            badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
            badge.setTextColor(0xFFFFFFFF);
            badge.setGravity(Gravity.CENTER);
            badge.setIncludeFontPadding(false);
            badge.setTypeface(Typeface.DEFAULT_BOLD);
            badge.setBackground(ovalDrawable(accent));
            card.addView(badge);
        }
        outer.addView(card);

        TextView title = new TextView(act);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        titleLp.topMargin = dp(act, 9f);
        title.setLayoutParams(titleLp);
        title.setMaxWidth(dp(act, 88f));
        title.setGravity(Gravity.CENTER);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        if (selected) {
            title.setText("本地图标");
            title.setTextColor(accent);
            title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        } else {
            title.setText("上传本地图标");
            title.setTextColor(normalText);
            title.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        }
        outer.addView(title);
        outer.setClickable(true);
        outer.setFocusable(true);
        outer.setOnClickListener(v -> pickLocalIcon(st));
        return outer;
    }

    // ---------------------------------------------------------------------------------------------
    // Header preview override
    // ---------------------------------------------------------------------------------------------

    static void onHeaderUpdated(Object headerView) {
        if (!(headerView instanceof View)) {
            return;
        }
        View header = (View) headerView;
        Activity act = findActivity(header.getContext());
        if (act == null) {
            return;
        }
        PageState st = stateOf(act);
        if (st != null && st.hasCustomVisual() && st.headerView != null) {
            st.applyHeaderPreview();
        }
    }

    private static void applyHeaderBitmaps(View header, Bitmap src) {
        if (header == null || src == null || src.isRecycled()) {
            return;
        }
        Activity act = findActivity(header.getContext());
        if (act == null) {
            return;
        }
        String[] names = {
                "preview_image_1_1", "preview_image_2_1",
                "preview_image_1_2", "preview_image_2_2"
        };
        // Fallback preview sizes in dp from large_icon_header_view.xml (used before first layout).
        int[][] fallbackDp = {{60, 60}, {165, 60}, {60, 142}, {120, 120}};
        for (int i = 0; i < names.length; i++) {
            ImageView iv = header.findViewById(id(act, names[i]));
            if (iv == null) {
                continue;
            }
            int w = iv.getWidth() > 0 ? iv.getWidth() : dp(act, fallbackDp[i][0]);
            int h = iv.getHeight() > 0 ? iv.getHeight() : dp(act, fallbackDp[i][1]);
            if (w <= 0 || h <= 0) {
                continue;
            }
            int maxOut = 480;
            float scale = Math.min(1f, maxOut / (float) Math.max(w, h));
            int outW = Math.max(1, Math.round(w * scale));
            int outH = Math.max(1, Math.round(h * scale));
            float cornerRatio = dp(act, 16f) / (float) Math.min(w, h);
            Bitmap bmp = IconArt.centerCropRounded(src, w, h, outW, outH, Math.min(0.5f, cornerRatio));
            if (bmp != null) {
                iv.setImageDrawable(null);
                iv.setImageBitmap(bmp);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Confirm / cancel / picker result
    // ---------------------------------------------------------------------------------------------

    static boolean onConfirmClick(XposedModule module, Activity act) {
        PageState st = stateOf(act);
        if (st == null) {
            return true;
        }
        if (st.committing) {
            return false;
        }
        String original = st.originalName == null ? "" : st.originalName;
        String input = HookContract.sanitizeName(st.nameEdit == null ? "" : st.nameEdit.getText().toString());
        String newCustomName = (input.isEmpty() || input.equals(original)) ? "" : input;
        boolean writeIcon = st.pendingBitmap != null && !st.pendingBitmap.isRecycled();

        try {
            if (writeIcon) {
                Uri iconUri = HookContract.iconUri(st.pkg);
                try (OutputStream os = act.getContentResolver().openOutputStream(iconUri, "w")) {
                    if (os == null) {
                        throw new IllegalStateException("openOutputStream returned null");
                    }
                    if (!st.pendingBitmap.compress(Bitmap.CompressFormat.PNG, 100, os)) {
                        throw new IllegalStateException("PNG compression failed");
                    }
                    os.flush();
                }
            }
            Bundle extras = new Bundle();
            extras.putString(HookContract.KEY_NAME, newCustomName);
            extras.putBoolean(HookContract.KEY_HAS_NEW_ICON, writeIcon);
            extras.putBoolean(HookContract.KEY_REMOVE_ICON, false);
            Bundle res = act.getContentResolver().call(
                    HookContract.BASE_URI, HookContract.METHOD_COMMIT, st.pkg, extras);
            if (res == null) {
                throw new IllegalStateException("provider commit returned null");
            }
            st.committing = true;
            if (writeIcon) {
                if (st.existingIcon != null && st.existingIcon != st.pendingBitmap) {
                    st.existingIcon.recycle();
                }
                st.existingIcon = st.pendingBitmap;
                st.pendingBitmap = null;
                st.hasCustomIcon = true;
            }
            Toast.makeText(act, "已保存，正在刷新桌面", Toast.LENGTH_SHORT).show();
            return true;
        } catch (Throwable t) {
            module.log(Log.WARN, TAG, "commit custom icon/name failed", t);
            Toast.makeText(act, "保存失败，请重试", Toast.LENGTH_SHORT).show();
            return false;
        }
    }

    static void onCancelClick(Activity act) {
        PageState st = stateOf(act);
        if (st == null) {
            return;
        }
        st.committing = false;
        if (st.pendingBitmap != null) {
            if (st.pendingBitmap != st.existingIcon) {
                st.pendingBitmap.recycle();
            }
            st.pendingBitmap = null;
        }
        if (st.nameEdit != null) {
            String reset = st.initialEditName == null ? "" : st.initialEditName;
            if (!reset.contentEquals(st.nameEdit.getText())) {
                st.nameEdit.setText(reset);
                st.nameEdit.setSelection(st.nameEdit.getText().length());
            }
            st.nameEdit.clearFocus();
            hideKeyboard(act, st.nameEdit);
        }
        st.refreshUploadTile();
        if (st.hasCustomVisual()) {
            st.applyHeaderPreview();
        }
    }

    static boolean handleActivityResult(
            XposedModule module, Activity act, int requestCode, int resultCode, Intent data) {
        if (requestCode != REQ_PICK_IMAGE) {
            return false;
        }
        if (resultCode != Activity.RESULT_OK || data == null || data.getData() == null) {
            return true;
        }
        final Uri uri = data.getData();
        Toast.makeText(act, "正在处理图片…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            Bitmap processed = null;
            try (InputStream in = act.getContentResolver().openInputStream(uri)) {
                byte[] bytes = IconArt.readAll(in);
                processed = IconArt.decodeScaled(bytes, 768);
            } catch (Throwable t) {
                processed = null;
            }
            final Bitmap result = processed;
            act.runOnUiThread(() -> {
                PageState st = stateOf(act);
                if (st == null) {
                    if (result != null) {
                        result.recycle();
                    }
                    return;
                }
                if (result == null) {
                    Toast.makeText(act, "无法读取这张图片", Toast.LENGTH_SHORT).show();
                    return;
                }
                if (st.pendingBitmap != null && st.pendingBitmap != st.existingIcon) {
                    st.pendingBitmap.recycle();
                }
                st.pendingBitmap = result;
                st.refreshUploadTile();
                st.applyHeaderPreview();
                Toast.makeText(act, "图标已选择，点击 √ 保存", Toast.LENGTH_SHORT).show();
            });
        }, "ic-icon-decode").start();
        return true;
    }

    private static void pickLocalIcon(PageState st) {
        Activity act = st.activity;
        if (act == null || act.isFinishing()) {
            return;
        }
        try {
            Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("image/*");
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            act.startActivityForResult(Intent.createChooser(intent, "选择本地图标"), REQ_PICK_IMAGE);
        } catch (Throwable t) {
            Toast.makeText(act, "没有可用的图片选择器", Toast.LENGTH_SHORT).show();
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Page state
    // ---------------------------------------------------------------------------------------------

    static final class PageState {
        final XposedModule module;
        final Activity activity;
        final String pkg;
        final View root;
        final LinearLayout scrollLayout;
        final String originalName;
        final String initialEditName;
        final boolean hideMore;

        LinearLayout nameContainer;
        EditText nameEdit;
        View purchasedList;
        Object adapter;
        int nativeCount = -1;
        View headerView;
        View moreTitle;
        View moreContainer;

        Bitmap existingIcon;
        Bitmap pendingBitmap;
        boolean hasCustomIcon;
        boolean committing;

        PageState(XposedModule module, Activity activity, String pkg, View root,
                  LinearLayout scrollLayout, String originalName, String initialEditName,
                  Bitmap existingIcon, boolean hasCustomIcon, boolean hideMore) {
            this.module = module;
            this.activity = activity;
            this.pkg = pkg;
            this.root = root;
            this.scrollLayout = scrollLayout;
            this.originalName = originalName;
            this.initialEditName = initialEditName;
            this.existingIcon = existingIcon;
            this.hasCustomIcon = hasCustomIcon;
            this.hideMore = hideMore;
        }

        boolean hasCustomVisual() {
            return pendingBitmap != null || existingIcon != null;
        }

        boolean isUploadPosition(int position) {
            return adapter != null && position >= 0 && position == computeNativeCount();
        }

        /** Number of real items in the native adapter (excludes our appended tile). */
        int computeNativeCount() {
            if (adapter != null) {
                Object data = Reflect.invokeNoArg(adapter, "getData");
                if (data instanceof List) {
                    return ((List<?>) data).size();
                }
            }
            return nativeCount >= 0 ? nativeCount : 0;
        }

        void applyHideMore() {
            if (!hideMore) {
                return;
            }
            if (moreTitle != null) {
                moreTitle.setVisibility(View.GONE);
            }
            if (moreContainer != null) {
                moreContainer.setVisibility(View.GONE);
            }
        }

        void refreshAfterReinject() {
            applyHideMore();
            refreshUploadTile();
            applyHeaderPreview();
        }

        void refreshUploadTile() {
            if (adapter == null) {
                return;
            }
            int pos = computeNativeCount();
            nativeCount = pos;
            Reflect.invoke(adapter, "notifyItemChanged",
                    new Class<?>[]{int.class}, pos);
        }

        void applyHeaderPreview() {
            Bitmap src = pendingBitmap != null ? pendingBitmap : existingIcon;
            if (src == null || src.isRecycled() || headerView == null) {
                return;
            }
            applyHeaderBitmaps(headerView, src);
            final View header = headerView;
            header.postDelayed(() -> {
                PageState cur = stateOf(activity);
                if (cur == this && !activity.isFinishing()) {
                    Bitmap now = pendingBitmap != null ? pendingBitmap : existingIcon;
                    if (now != null && !now.isRecycled()) {
                        applyHeaderBitmaps(header, now);
                    }
                }
            }, 200L);
        }

        void release() {
            if (pendingBitmap != null && pendingBitmap != existingIcon) {
                pendingBitmap.recycle();
            }
            pendingBitmap = null;
            if (existingIcon != null) {
                existingIcon.recycle();
            }
            existingIcon = null;
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------------------------------

    private static PageState stateOf(Activity act) {
        synchronized (STATES) {
            return STATES.get(act);
        }
    }

    private static Activity findActivity(Context context) {
        Context c = context;
        while (c instanceof ContextWrapper) {
            if (c instanceof Activity) {
                return (Activity) c;
            }
            Context next = ((ContextWrapper) c).getBaseContext();
            if (next == c) {
                break;
            }
            c = next;
        }
        return c instanceof Activity ? (Activity) c : null;
    }

    private static String resolveAppLabel(Context ctx, String pkg) {
        try {
            PackageManager pm = ctx.getPackageManager();
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            CharSequence label = pm.getApplicationLabel(ai);
            return label == null ? null : label.toString();
        } catch (Throwable t) {
            return null;
        }
    }

    private static int id(Context ctx, String name) {
        return ctx.getResources().getIdentifier(name, "id", ctx.getPackageName());
    }

    private static int dp(Context ctx, float dp) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, dp, ctx.getResources().getDisplayMetrics()));
    }

    private static GradientDrawable roundedDrawable(int color, int radiusPx) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setColor(color);
        d.setCornerRadius(radiusPx);
        return d;
    }

    private static GradientDrawable ovalDrawable(int color) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(color);
        return d;
    }

    private static void hideKeyboard(Activity act, View view) {
        try {
            InputMethodManager imm = (InputMethodManager) act.getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null && view != null) {
                imm.hideSoftInputFromWindow(view.getWindowToken(), 0);
            }
        } catch (Throwable ignored) {
        }
    }
}