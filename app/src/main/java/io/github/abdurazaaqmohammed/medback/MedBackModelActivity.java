package io.github.abdurazaaqmohammed.medback;

import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;

import io.github.abdurazaaqmohammed.agent.AgentStore;
import io.github.abdurazaaqmohammed.ui.common.base.BaseActivity;

/**
 * The one screen that gets the model onto the phone: what it costs, how far the download has got,
 * and the button that deletes it again. Nothing here runs a model; the chat does that.
 */
public class MedBackModelActivity extends BaseActivity {

    private MedBackModelStore store;
    private MedBackDownloads downloads;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private TextView state;
    private MaterialButton action;
    private CheckBox wifiOnly;
    private CheckBox offline;
    private MedBackModel model = MedBackCatalog.INSTANCE.getQWEN_08B();
    private long downloadId = -1;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        store = MedBackDownloads.Companion.storeFor(this);
        downloads = new MedBackDownloads(this, store);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setFitsSystemWindows(true);
        MaterialToolbar bar = new MaterialToolbar(this);
        bar.setTitle("MedBack on this phone");
        root.addView(bar, new LinearLayout.LayoutParams(-1, -2));

        ScrollView scroll = new ScrollView(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        int p = dpPx(16);
        col.setPadding(p, p, p, p);
        scroll.addView(col, new ViewGroup.LayoutParams(-1, -2));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        setContentView(root);

        TextView title = new TextView(this);
        title.setText(model.getName() + "  " + model.getQuantization() + "  -  " + model.sizeLabel());
        title.setTextSize(18f);
        col.addView(title);

        TextView licence = new TextView(this);
        licence.setText("Licence " + model.getLicence() + ", " + model.getParameters()
                + " parameters. Runs on the phone, no network once downloaded.");
        licence.setTextSize(13f);
        col.addView(licence);

        state = new TextView(this);
        state.setTextSize(15f);
        state.setPadding(0, dpPx(12), 0, dpPx(12));
        col.addView(state);

        action = new MaterialButton(this);
        action.setOnClickListener(v -> onAction());
        col.addView(action, new LinearLayout.LayoutParams(-1, -2));

        wifiOnly = new CheckBox(this);
        wifiOnly.setText("Download on Wi-Fi only");
        wifiOnly.setChecked(true);
        col.addView(wifiOnly);

        offline = new CheckBox(this);
        offline.setText("Answer from the phone (offline) instead of the online provider");
        SharedPreferences prefs = AgentStore.prefs(this);
        offline.setChecked(MedBackEngine.INSTANCE.usesLocalModel(prefs));
        offline.setOnCheckedChangeListener((v, checked) -> prefs.edit()
                .putString(MedBackEngine.PREF_BACKEND, checked ? MedBackEngine.BACKEND_LOCAL : MedBackEngine.BACKEND_HOSTED)
                .apply());
        col.addView(offline);

        TextView note = new TextView(this);
        note.setTextSize(12f);
        note.setText("The phone model is small. It follows the same tools and rules as the online one, "
                + "but expect shorter answers and more mistakes, especially in smali. If it is not "
                + "downloaded the chat says so instead of guessing.");
        col.addView(note);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
        ui.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (isFinishing()) return;
                refresh();
                ui.postDelayed(this, 1000);
            }
        }, 1000);
    }

    private void onAction() {
        MedBackModelStore.Status status = downloads.status(model, downloadId);
        if (status.getState() == MedBackModelStore.State.DOWNLOADING) {
            if (downloadId > 0) downloads.cancel(downloadId);
            downloadId = -1;
            refresh();
            return;
        }
        if (status.getState() == MedBackModelStore.State.READY) {
            store.delete(model);
            refresh();
            return;
        }
        MedBackDownloads.Result result = downloads.start(model, wifiOnly.isChecked());
        if (result instanceof MedBackDownloads.Result.Started started) {
            downloadId = started.getDownloadId();
        } else if (result instanceof MedBackDownloads.Result.Refused refused) {
            state.setText(refused.getReason());
        }
        refresh();
    }

    private void refresh() {
        MedBackModelStore.Status status = downloads.status(model, downloadId > 0 ? downloadId : null);
        state.setText(status.line());
        switch (status.getState()) {
            case DOWNLOADING -> action.setText("Cancel the download");
            case READY -> action.setText("Delete the model (" + model.sizeLabel() + ")");
            default -> action.setText("Download (" + model.sizeLabel() + ", Wi-Fi only by default)");
        }
    }
}
