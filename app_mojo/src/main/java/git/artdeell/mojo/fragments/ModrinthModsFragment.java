package git.artdeell.mojo.fragments;

import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Scanner;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import git.artdeell.mojo.MojoApplication;
import git.artdeell.mojo.R;
import git.artdeell.mojo.instances.Instance;
import git.artdeell.mojo.instances.Instances;

/** NyxorLauncher: in-app Modrinth browser. Pick instance + type (mod / resource pack / shader), search, one-tap install. */
public class ModrinthModsFragment extends Fragment {
    public static final String TAG = "ModrinthModsFragment";
    private static final String API = "https://api.modrinth.com/v2";
    private static final String[] TYPES = {"Mods", "Resource Packs", "Shader Packs"};
    private static final String[] TYPE_FACET = {"mod", "resourcepack", "shader"};
    private static final String[] TYPE_DIR = {"mods", "resourcepacks", "shaderpacks"};

    private final List<Instance> mInstances = new ArrayList<>();
    private final List<JSONObject> mHits = new ArrayList<>();
    private Spinner mInstanceSpinner;
    private Spinner mTypeSpinner;
    private EditText mSearch;
    private TextView mStatus;
    private ArrayAdapter<String> mAdapter;

    public ModrinthModsFragment() { super(); }

    @Nullable
    @Override
    public View onCreateView(@NonNull android.view.LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        float d = getResources().getDisplayMetrics().density;
        int pad = (int) (14 * d);
        LinearLayout root = new LinearLayout(requireContext());
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);
        root.setBackgroundResource(R.drawable.nyxor_bg_gradient);

        TextView title = new TextView(requireContext());
        title.setText("Modrinth Downloads");
        title.setTextColor(Color.WHITE);
        title.setTextSize(22);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        root.addView(title);

        mStatus = new TextView(requireContext());
        mStatus.setTextColor(0xFFFCA5A5);
        mStatus.setTextSize(13);
        root.addView(mStatus);

        LinearLayout row1 = new LinearLayout(requireContext());
        row1.setOrientation(LinearLayout.HORIZONTAL);
        mInstanceSpinner = new Spinner(requireContext());
        mTypeSpinner = new Spinner(requireContext());
        mTypeSpinner.setAdapter(new ArrayAdapter<>(requireContext(), android.R.layout.simple_spinner_dropdown_item, TYPES));
        row1.addView(mInstanceSpinner, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.4f));
        row1.addView(mTypeSpinner, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(row1);

        LinearLayout row2 = new LinearLayout(requireContext());
        row2.setOrientation(LinearLayout.HORIZONTAL);
        mSearch = new EditText(requireContext());
        mSearch.setHint("Search Modrinth… e.g. Sodium");
        mSearch.setTextColor(Color.WHITE);
        mSearch.setHintTextColor(0xFFAAAAAA);
        mSearch.setSingleLine(true);
        Button go = new Button(requireContext());
        go.setText("Search");
        go.setOnClickListener(v -> search());
        row2.addView(mSearch, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row2.addView(go);
        root.addView(row2);

        ListView list = new ListView(requireContext());
        mAdapter = new ArrayAdapter<String>(requireContext(), android.R.layout.simple_list_item_2, android.R.id.text1, new ArrayList<>()) {
            @NonNull @Override
            public View getView(int pos, @Nullable View cv, @NonNull ViewGroup parent) {
                View v = super.getView(pos, cv, parent);
                ((TextView) v.findViewById(android.R.id.text1)).setTextColor(Color.WHITE);
                ((TextView) v.findViewById(android.R.id.text2)).setTextColor(0xFFCCCCCC);
                try {
                    JSONObject h = mHits.get(pos);
                    ((TextView) v.findViewById(android.R.id.text1)).setText(h.optString("title"));
                    ((TextView) v.findViewById(android.R.id.text2)).setText(
                            h.optString("description") + "\n⬇ " + h.optLong("downloads") + "  •  tap to install");
                } catch (Exception ignored) {}
                return v;
            }
        };
        list.setAdapter(mAdapter);
        list.setOnItemClickListener((p, v, pos, id) -> install(pos));
        root.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        loadInstances();
        return root;
    }

    private void loadInstances() {
        MojoApplication.sExecutorService.execute(() -> {
            try {
                List<Instance> all = Instances.loadAllInstances();
                Instance selected = Instances.loadSelectedInstance();
                runUi(() -> {
                    mInstances.clear();
                    mInstances.addAll(all);
                    List<String> names = new ArrayList<>();
                    int sel = 0;
                    for (int i = 0; i < all.size(); i++) {
                        Instance in = all.get(i);
                        names.add(in.name + "  (" + in.versionId + ")");
                        if (selected != null && in.name != null && in.name.equals(selected.name)) sel = i;
                    }
                    mInstanceSpinner.setAdapter(new ArrayAdapter<>(requireContext(), android.R.layout.simple_spinner_dropdown_item, names));
                    mInstanceSpinner.setSelection(sel);
                    mStatus.setText(all.isEmpty() ? "No instance found. Create one first." :
                            "Pick instance + type, then search. Installs go into that instance.");
                    if (!all.isEmpty()) search();
                });
            } catch (Exception e) {
                runUi(() -> mStatus.setText("Could not load instances: " + e.getMessage()));
            }
        });
    }

    private Instance currentInstance() {
        int i = mInstanceSpinner.getSelectedItemPosition();
        return (i >= 0 && i < mInstances.size()) ? mInstances.get(i) : null;
    }

    private String mcVersion(Instance in) {
        if (in == null || in.versionId == null) return null;
        Matcher m = Pattern.compile("(\\d+\\.\\d+(?:\\.\\d+)?)").matcher(in.versionId);
        String last = null;
        while (m.find()) last = m.group(1);
        return last;
    }

    private String loader(Instance in) {
        if (in == null || in.versionId == null) return null;
        String v = in.versionId.toLowerCase();
        if (v.contains("fabric")) return "fabric";
        if (v.contains("quilt")) return "quilt";
        if (v.contains("neoforge")) return "neoforge";
        if (v.contains("forge")) return "forge";
        return null;
    }

    private void search() {
        Instance in = currentInstance();
        int type = mTypeSpinner.getSelectedItemPosition();
        String q = mSearch.getText().toString().trim();
        mStatus.setText("Searching…");
        MojoApplication.sExecutorService.execute(() -> {
            try {
                JSONArray facets = new JSONArray();
                facets.put(new JSONArray().put("project_type:" + TYPE_FACET[type]));
                String mc = mcVersion(in);
                if (mc != null) facets.put(new JSONArray().put("versions:" + mc));
                String ld = type == 0 ? loader(in) : null;
                if (ld != null) facets.put(new JSONArray().put("categories:" + ld));
                String url = API + "/search?limit=30&index=downloads&query=" +
                        URLEncoder.encode(q, "UTF-8") + "&facets=" + URLEncoder.encode(facets.toString(), "UTF-8");
                JSONObject res = new JSONObject(httpGet(url));
                JSONArray hits = res.getJSONArray("hits");
                runUi(() -> {
                    mHits.clear();
                    mAdapter.clear();
                    for (int i = 0; i < hits.length(); i++) {
                        mHits.add(hits.optJSONObject(i));
                        mAdapter.add(hits.optJSONObject(i).optString("title"));
                    }
                    mAdapter.notifyDataSetChanged();
                    mStatus.setText(hits.length() == 0 ? "No results for this instance/version. Try another search." :
                            hits.length() + " results" + (mc != null ? " for Minecraft " + mc : "") + " — tap one to install.");
                });
            } catch (Exception e) {
                runUi(() -> mStatus.setText("Search failed (net?): " + e.getMessage()));
            }
        });
    }

    private void install(int pos) {
        if (pos < 0 || pos >= mHits.size()) return;
        Instance in = currentInstance();
        if (in == null) { toast("Pick an instance first"); return; }
        int type = mTypeSpinner.getSelectedItemPosition();
        JSONObject hit = mHits.get(pos);
        String projectId = hit.optString("project_id");
        String title = hit.optString("title");
        mStatus.setText("Installing " + title + "…");
        MojoApplication.sExecutorService.execute(() -> {
            try {
                File dir = new File(in.getGameDirectory(), TYPE_DIR[type]);
                if (!dir.exists()) dir.mkdirs();
                List<String> done = new ArrayList<>();
                installProject(projectId, in, type, dir, done, 0);
                runUi(() -> {
                    mStatus.setText("Installed into " + in.name + "/" + TYPE_DIR[type] + ": " + String.join(", ", done));
                    toast("Installed: " + title);
                });
            } catch (Exception e) {
                runUi(() -> mStatus.setText("Install failed: " + e.getMessage()));
            }
        });
    }

    private void installProject(String projectId, Instance in, int type, File dir, List<String> done, int depth) throws Exception {
        StringBuilder url = new StringBuilder(API + "/project/" + projectId + "/version");
        List<String> params = new ArrayList<>();
        String mc = mcVersion(in);
        if (mc != null) params.add("game_versions=" + URLEncoder.encode("[\"" + mc + "\"]", "UTF-8"));
        String ld = type == 0 ? loader(in) : null;
        if (ld != null) params.add("loaders=" + URLEncoder.encode("[\"" + ld + "\"]", "UTF-8"));
        if (!params.isEmpty()) url.append("?").append(String.join("&", params));
        JSONArray versions = new JSONArray(httpGet(url.toString()));
        if (versions.length() == 0) throw new Exception("No file for Minecraft " + mc + (ld != null ? " / " + ld : ""));
        JSONObject ver = versions.getJSONObject(0);
        JSONArray files = ver.getJSONArray("files");
        JSONObject file = files.getJSONObject(0);
        for (int i = 0; i < files.length(); i++)
            if (files.getJSONObject(i).optBoolean("primary")) file = files.getJSONObject(i);
        String name = file.getString("filename");
        download(file.getString("url"), new File(dir, name));
        done.add(name);
        if (depth == 0 && type == 0) {
            JSONArray deps = ver.optJSONArray("dependencies");
            if (deps != null) for (int i = 0; i < deps.length(); i++) {
                JSONObject dep = deps.getJSONObject(i);
                if ("required".equals(dep.optString("dependency_type")) && dep.has("project_id") && !dep.isNull("project_id")) {
                    try { installProject(dep.getString("project_id"), in, type, dir, done, 1); }
                    catch (Exception ignored) {}
                }
            }
        }
    }

    private String httpGet(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestProperty("User-Agent", "NyxorLauncher/1.0 (nyxora_xd)");
        c.setConnectTimeout(15000); c.setReadTimeout(30000);
        try (InputStream is = c.getInputStream(); Scanner s = new Scanner(is, StandardCharsets.UTF_8.name())) {
            return s.useDelimiter("\\A").next();
        }
    }

    private void download(String url, File out) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestProperty("User-Agent", "NyxorLauncher/1.0 (nyxora_xd)");
        c.setConnectTimeout(60000); c.setReadTimeout(120000);
        Exception last = null;
        for (int attempt = 0; attempt < 3; attempt++) {
            try {
                HttpURLConnection cc = (HttpURLConnection) new URL(url).openConnection();
                cc.setRequestProperty("User-Agent", "NyxorLauncher/1.0 (nyxora_xd)");
                cc.setConnectTimeout(60000); cc.setReadTimeout(120000);
                try (InputStream is = cc.getInputStream(); FileOutputStream os = new FileOutputStream(out)) {
                    byte[] buf = new byte[65536]; int n;
                    while ((n = is.read(buf)) > 0) os.write(buf, 0, n);
                }
                return;
            } catch (Exception e) { last = e; Thread.sleep(2000); }
        }
        throw last;
    }

    private void runUi(Runnable r) {
        if (getActivity() != null) getActivity().runOnUiThread(r);
    }

    private void toast(String msg) {
        Toast t = Toast.makeText(requireContext(), msg, Toast.LENGTH_LONG);
        t.setGravity(Gravity.BOTTOM, 0, 80);
        t.show();
    }
}
