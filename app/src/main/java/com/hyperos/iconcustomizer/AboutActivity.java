package com.hyperos.iconcustomizer;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.ImageButton;
import android.widget.TextView;
import android.widget.Toast;

/**
 * About page styled after HyperCeiler: centered logo/title/version with grouped cards.
 */
public final class AboutActivity extends Activity {
    private static final String URL_REPO = "https://github.com/" + BuildConfig.GITHUB_REPO;
    private static final String URL_ISSUES = URL_REPO + "/issues";
    private static final String URL_LICENSE = "https://www.gnu.org/licenses/gpl-3.0.html";
    private static final String URL_STYLE_REF = "https://github.com/ReChronoRain/HyperCeiler";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_about);

        ImageButton back = findViewById(R.id.btn_back);
        back.setOnClickListener(v -> finish());

        TextView version = findViewById(R.id.tv_version);
        version.setText("版本 " + BuildConfig.VERSION_NAME);

        TextView source = findViewById(R.id.tv_source);
        source.setText("github.com/" + BuildConfig.GITHUB_REPO);

        TextView issues = findViewById(R.id.tv_issues);
        issues.setText("github.com/" + BuildConfig.GITHUB_REPO + "/issues");

        findViewById(R.id.row_source).setOnClickListener(v -> openUrl(URL_REPO));
        findViewById(R.id.row_issues).setOnClickListener(v -> openUrl(URL_ISSUES));
        findViewById(R.id.row_license).setOnClickListener(v -> openUrl(URL_LICENSE));
        findViewById(R.id.row_style_ref).setOnClickListener(v -> openUrl(URL_STYLE_REF));
    }

    private void openUrl(String url) {
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            startActivity(intent);
        } catch (Throwable t) {
            Toast.makeText(this, R.string.toast_no_browser, Toast.LENGTH_SHORT).show();
        }
    }
}