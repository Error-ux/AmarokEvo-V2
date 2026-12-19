package deltazero.amarok.mpvex;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.text.format.Formatter;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputEditText;

import java.util.ArrayList;
import java.util.List;

import deltazero.amarok.AmarokActivity;
import deltazero.amarok.R;
import deltazero.amarok.utils.AppExecutors;
import deltazero.amarok.utils.FileTreeHelper;

/**
 * mpvEx Media Hub & Network Stream Browser supporting direct URL playback (HTTP/HLS/DASH/RTSP/RTMP),
 * SMB2/3, FTP, and WebDAV server browsing, local file playback, and resume history.
 */
public class NetworkStreamBrowserActivity extends AmarokActivity {

    private enum Mode { SERVERS, REMOTE_FILES, HISTORY }

    private static class DisplayRow {
        final String title;
        final String subtitle;
        final int iconRes;
        final boolean showDelete;
        final Object payload;

        DisplayRow(String title, String subtitle, int iconRes, boolean showDelete, Object payload) {
            this.title = title;
            this.subtitle = subtitle;
            this.iconRes = iconRes;
            this.showDelete = showDelete;
            this.payload = payload;
        }
    }

    private TextInputEditText etStreamUrl;
    private View breadcrumbBar;
    private TextView tvRemotePath, tvEmpty;
    private ProgressBar progressBar;
    private RowAdapter adapter;

    private Mode mode = Mode.SERVERS;
    private MpvConfigStore.NetworkServer activeServer = null;
    private String currentRemotePath = "/";

    private final ActivityResultLauncher<String[]> localMediaLauncher =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), uri -> {
                if (uri == null) return;
                String mime = getContentResolver().getType(uri);
                boolean audioOnly = mime != null && mime.startsWith("audio/");
                Intent viewIntent = new Intent(this, MpvPlayerActivity.class);
                viewIntent.setAction(Intent.ACTION_VIEW);
                viewIntent.setDataAndType(uri, mime != null ? mime : "video/*");
                viewIntent.putExtra(MpvPlayerActivity.EXTRA_AUDIO_ONLY, audioOnly);
                viewIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivity(viewIntent);
            });

    public static void start(@NonNull Context context) {
        context.startActivity(new Intent(context, NetworkStreamBrowserActivity.class));
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_network_browser);
        applyEdgeToEdgeInsets(findViewById(R.id.network_browser_root));

        MaterialToolbar toolbar = findViewById(R.id.network_toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        etStreamUrl = findViewById(R.id.et_stream_url);
        breadcrumbBar = findViewById(R.id.remote_breadcrumb_bar);
        tvRemotePath = findViewById(R.id.tv_remote_path);
        tvEmpty = findViewById(R.id.tv_empty_state);
        progressBar = findViewById(R.id.network_progress);

        RecyclerView rv = findViewById(R.id.rv_network_items);
        rv.setLayoutManager(new LinearLayoutManager(this));
        adapter = new RowAdapter();
        rv.setAdapter(adapter);

        findViewById(R.id.btn_play_url).setOnClickListener(v -> {
            String url = etStreamUrl.getText() == null ? "" : etStreamUrl.getText().toString().trim();
            if (!isValidStreamUrl(url)) {
                Toast.makeText(this, "Enter a valid stream URL (http/https/rtsp/rtmp/mms)", Toast.LENGTH_SHORT).show();
                return;
            }
            Uri u = Uri.parse(url);
            String title = u.getLastPathSegment() != null ? u.getLastPathSegment() : url;
            MpvPlayerActivity.startSingle(this, url, title, false);
        });

        findViewById(R.id.btn_pick_local_media).setOnClickListener(v ->
                localMediaLauncher.launch(new String[]{"video/*", "audio/*"}));

        findViewById(R.id.btn_add_server).setOnClickListener(v -> showAddServerDialog());
        findViewById(R.id.btn_tab_servers).setOnClickListener(v -> showServers());
        findViewById(R.id.btn_tab_history).setOnClickListener(v -> showHistory());
        findViewById(R.id.btn_remote_up).setOnClickListener(v -> navigateRemoteUp());

        showServers();
    }

    private void showServers() {
        mode = Mode.SERVERS;
        activeServer = null;
        breadcrumbBar.setVisibility(View.GONE);
        progressBar.setVisibility(View.GONE);

        List<MpvConfigStore.NetworkServer> servers = MpvConfigStore.getServers(this);
        List<DisplayRow> rows = new ArrayList<>();
        for (MpvConfigStore.NetworkServer s : servers) {
            String sub = s.protocol + " • " + s.host + (s.port > 0 ? ":" + s.port : "") + " " + s.shareOrPath;
            rows.add(new DisplayRow(
                    s.name.isEmpty() ? s.host : s.name,
                    sub,
                    R.drawable.ic_network_stream,
                    true,
                    s
            ));
        }
        adapter.submit(rows);
        tvEmpty.setText("No saved SMB, FTP, or WebDAV servers yet.\nTap 'Add SMB/FTP/DAV' or stream any URL above.");
        tvEmpty.setVisibility(rows.isEmpty() ? View.VISIBLE : View.GONE);
    }

    public static boolean isValidStreamUrl(@Nullable String raw) {
        if (raw == null) return false;
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) return false;
        String lower = trimmed.toLowerCase(java.util.Locale.ROOT);
        boolean schemeOk = lower.startsWith("http://") || lower.startsWith("https://")
                || lower.startsWith("rtsp://") || lower.startsWith("rtmp://")
                || lower.startsWith("mms://");
        if (!schemeOk) return false;
        int idx = trimmed.indexOf("://");
        return idx + 3 < trimmed.length() && trimmed.charAt(idx + 3) != ' ';
    }

    private void showHistory() {
        mode = Mode.HISTORY;
        activeServer = null;
        breadcrumbBar.setVisibility(View.GONE);
        progressBar.setVisibility(View.GONE);

        List<MpvConfigStore.HistoryEntry> history = MpvConfigStore.getHistory(this);
        List<DisplayRow> rows = new ArrayList<>();
        for (MpvConfigStore.HistoryEntry h : history) {
            if (h.mediaKey != null && h.mediaKey.startsWith("http://127.0.0.1:")) {
                continue;
            }
            String posText = h.positionSec > 2
                    ? "Resume at " + MpvPlayerDialogs.formatTime(h.positionSec) + " / " + MpvPlayerDialogs.formatTime(h.durationSec)
                    : "Completed • " + MpvPlayerDialogs.formatTime(h.durationSec);
            rows.add(new DisplayRow(
                    h.title,
                    posText,
                    h.audioOnly ? R.drawable.ic_audiotrack : R.drawable.ic_movie,
                    true,
                    h
            ));
        }
        adapter.submit(rows);
        tvEmpty.setText("No playback history yet.");
        tvEmpty.setVisibility(rows.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void browseServer(MpvConfigStore.NetworkServer server, String path) {
        mode = Mode.REMOTE_FILES;
        activeServer = server;
        currentRemotePath = path;
        breadcrumbBar.setVisibility(View.VISIBLE);
        tvRemotePath.setText(server.name + " : " + path);
        tvEmpty.setVisibility(View.GONE);
        progressBar.setVisibility(View.VISIBLE);
        adapter.submit(new ArrayList<>());

        AppExecutors.io().execute(() -> {
            try {
                List<NetworkMediaClient.RemoteEntry> entries = NetworkMediaClient.listDirectory(server, path);
                List<DisplayRow> rows = new ArrayList<>();
                for (NetworkMediaClient.RemoteEntry e : entries) {
                    int icon = e.isDirectory ? R.drawable.ic_folder : (
                            FileTreeHelper.isAudioFile(e.name) ? R.drawable.ic_audiotrack : R.drawable.ic_movie);
                    String sub = e.isDirectory ? "Folder" : Formatter.formatShortFileSize(this, Math.max(0, e.size));
                    rows.add(new DisplayRow(e.name, sub, icon, false, e));
                }
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    progressBar.setVisibility(View.GONE);
                    adapter.submit(rows);
                    tvEmpty.setText("Empty remote folder");
                    tvEmpty.setVisibility(rows.isEmpty() ? View.VISIBLE : View.GONE);
                });
            } catch (Exception ex) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    progressBar.setVisibility(View.GONE);
                    tvEmpty.setText("Connection failed: " + ex.getMessage());
                    tvEmpty.setVisibility(View.VISIBLE);
                });
            }
        });
    }

    private void navigateRemoteUp() {
        if (activeServer == null) {
            showServers();
            return;
        }
        String p = currentRemotePath == null ? "" : currentRemotePath.replace('\\', '/');
        String root = activeServer.shareOrPath == null ? "" : activeServer.shareOrPath.replace('\\', '/');
        if (p.isEmpty() || "/".equals(p) || p.equals(root)) {
            showServers();
            return;
        }
        String trimmed = p.endsWith("/") ? p.substring(0, p.length() - 1) : p;
        int sep = trimmed.lastIndexOf('/');
        if (sep <= 0) {
            browseServer(activeServer, "SMB".equalsIgnoreCase(activeServer.protocol) ? "" : "/");
        } else {
            browseServer(activeServer, trimmed.substring(0, sep));
        }
    }

    private void openRemoteFile(NetworkMediaClient.RemoteEntry entry) {
        if (activeServer == null) return;
        progressBar.setVisibility(View.VISIBLE);
        AppExecutors.io().execute(() -> {
            try {
                String streamUrl = NetworkMediaClient.createPlayableStreamUrl(activeServer, entry);
                boolean audio = FileTreeHelper.isAudioFile(entry.name);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    progressBar.setVisibility(View.GONE);
                    MpvPlayerActivity.startSingle(this, streamUrl, entry.name, audio);
                });
            } catch (Exception ex) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    progressBar.setVisibility(View.GONE);
                    Toast.makeText(this, "Stream error: " + ex.getMessage(), Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private void showAddServerDialog() {
        ScrollView sv = new ScrollView(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(48, 24, 48, 16);
        sv.addView(box);

        Spinner spProto = new Spinner(this);
        spProto.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item,
                new String[]{"SMB", "FTP", "WEBDAV"}));
        box.addView(spProto);

        EditText etName = makeField("Label (e.g. Home NAS)", InputType.TYPE_CLASS_TEXT);
        EditText etHost = makeField("Host / IP (e.g. 192.168.1.10)", InputType.TYPE_CLASS_TEXT);
        EditText etPort = makeField("Port (optional: 445 / 21 / 80)", InputType.TYPE_CLASS_NUMBER);
        EditText etPath = makeField("Share or Path (e.g. media or /videos)", InputType.TYPE_CLASS_TEXT);
        EditText etUser = makeField("Username (optional)", InputType.TYPE_CLASS_TEXT);
        EditText etPass = makeField("Password (optional)", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        CheckBox cbHttps = new CheckBox(this);
        cbHttps.setText("Use HTTPS (WebDAV)");
        spProto.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(android.widget.AdapterView<?> parent, View view, int pos, long id) {
                String proto = String.valueOf(parent.getItemAtPosition(pos));
                cbHttps.setVisibility("WEBDAV".equalsIgnoreCase(proto) ? View.VISIBLE : View.GONE);
            }
            @Override
            public void onNothingSelected(android.widget.AdapterView<?> parent) {}
        });

        box.addView(etName);
        box.addView(etHost);
        box.addView(etPort);
        box.addView(etPath);
        box.addView(etUser);
        box.addView(etPass);
        box.addView(cbHttps);

        new MaterialAlertDialogBuilder(this)
                .setTitle("Add Media Server")
                .setView(sv)
                .setPositiveButton("Save", (d, w) -> {
                    String host = etHost.getText().toString().trim();
                    if (host.isEmpty()) {
                        Toast.makeText(this, "Host is required", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    MpvConfigStore.NetworkServer s = new MpvConfigStore.NetworkServer();
                    s.protocol = spProto.getSelectedItem().toString();
                    s.name = etName.getText().toString().trim();
                    s.host = host;
                    try {
                        String p = etPort.getText().toString().trim();
                        s.port = p.isEmpty() ? 0 : Integer.parseInt(p);
                    } catch (NumberFormatException ignored) { s.port = 0; }
                    String path = etPath.getText().toString().trim();
                    s.shareOrPath = path.isEmpty() ? ("SMB".equals(s.protocol) ? "" : "/") : path;
                    s.username = etUser.getText().toString().trim();
                    s.password = etPass.getText().toString();
                    s.useHttps = cbHttps.isChecked();
                    MpvConfigStore.saveServer(this, s);
                    showServers();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private EditText makeField(String hint, int inputType) {
        EditText et = new EditText(this);
        et.setHint(hint);
        et.setInputType(inputType);
        et.setSingleLine(true);
        return et;
    }

    private class RowAdapter extends RecyclerView.Adapter<RowAdapter.VH> {
        private final List<DisplayRow> items = new ArrayList<>();

        void submit(List<DisplayRow> newItems) {
            items.clear();
            items.addAll(newItems);
            notifyDataSetChanged();
        }

        @NonNull
        @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_network_entry, parent, false);
            return new VH(v);
        }

        @Override
        public void onBindViewHolder(@NonNull VH h, int position) {
            DisplayRow row = items.get(position);
            h.icon.setImageResource(row.iconRes);
            h.title.setText(row.title);
            h.subtitle.setText(row.subtitle);
            h.btnDelete.setVisibility(row.showDelete ? View.VISIBLE : View.GONE);

            h.itemView.setOnClickListener(v -> {
                if (row.payload instanceof MpvConfigStore.NetworkServer s) {
                    String initialPath = "SMB".equalsIgnoreCase(s.protocol) ? "" : s.shareOrPath;
                    browseServer(s, initialPath);
                } else if (row.payload instanceof NetworkMediaClient.RemoteEntry e) {
                    if (e.isDirectory) {
                        browseServer(activeServer, e.fullPath);
                    } else {
                        openRemoteFile(e);
                    }
                } else if (row.payload instanceof MpvConfigStore.HistoryEntry he) {
                    MpvPlayerActivity.startSingle(NetworkStreamBrowserActivity.this, he.mediaKey, he.title, he.audioOnly);
                }
            });

            h.btnDelete.setOnClickListener(v -> {
                if (row.payload instanceof MpvConfigStore.NetworkServer s) {
                    MpvConfigStore.deleteServer(NetworkStreamBrowserActivity.this, s.id);
                    showServers();
                } else if (row.payload instanceof MpvConfigStore.HistoryEntry) {
                    MpvConfigStore.clearHistory(NetworkStreamBrowserActivity.this);
                    showHistory();
                }
            });
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        class VH extends RecyclerView.ViewHolder {
            final ImageView icon;
            final TextView title, subtitle;
            final ImageButton btnDelete;

            VH(@NonNull View itemView) {
                super(itemView);
                icon = itemView.findViewById(R.id.iv_entry_icon);
                title = itemView.findViewById(R.id.tv_entry_title);
                subtitle = itemView.findViewById(R.id.tv_entry_subtitle);
                btnDelete = itemView.findViewById(R.id.btn_entry_action);
            }
        }
    }
}
