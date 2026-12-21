package cn.palette.studio;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Custom colour presets in app-private storage. Presets never include crop or rotation. */
final class Presets {
    static final class Preset {
        final String name;
        final EditState state;
        Preset(String name, EditState state) {
            this.name = name;
            this.state = state;
        }
    }

    static final int LIMIT = 20;
    private static final String STORE = "palette_presets";
    private static final String KEY = "items";
    private final SharedPreferences prefs;

    Presets(Context context) {
        prefs = context.getApplicationContext().getSharedPreferences(STORE, Context.MODE_PRIVATE);
    }

    List<Preset> list() { return decode(prefs.getString(KEY, "")); }

    boolean save(String name, EditState state) {
        List<Preset> items = list();
        if (items.size() >= LIMIT) return false;
        items.add(new Preset(name, state.params()));
        write(items);
        return true;
    }

    boolean remove(int index) {
        List<Preset> items = list();
        if (index < 0 || index >= items.size()) return false;
        items.remove(index);
        write(items);
        return true;
    }

    private void write(List<Preset> items) {
        prefs.edit().putString(KEY, encode(items)).apply();
    }

    static String encode(List<Preset> items) {
        JSONArray array = new JSONArray();
        for (Preset preset : items) {
            try {
                JSONObject item = new JSONObject();
                item.put("name", preset.name);
                item.put("params", write(preset.state));
                array.put(item);
            } catch (JSONException ignored) {
                // Skip a broken entry; the rest of the list is still saved.
            }
        }
        return array.toString();
    }

    static List<Preset> decode(String raw) {
        List<Preset> items = new ArrayList<>();
        if (raw == null || raw.isEmpty()) return items;
        try {
            JSONArray array = new JSONArray(raw);
            for (int i = 0; i < array.length() && items.size() < LIMIT; i++) {
                JSONObject item = array.optJSONObject(i);
                if (item == null) continue;
                EditState state = read(item.optJSONObject("params"));
                if (state != null) items.add(new Preset(item.optString("name", "预设"), state));
            }
        } catch (JSONException ignored) {
            // A corrupted store reads as empty; the next save rewrites it.
        }
        return items;
    }

    private static JSONObject write(EditState s) throws JSONException {
        JSONObject o = new JSONObject();
        o.put("style", s.style);
        o.put("tone", s.tone);
        o.put("color", s.color);
        o.put("strength", s.strength);
        o.put("filter", s.filter);
        o.put("filterStrength", s.filterStrength);
        JSONArray values = new JSONArray();
        for (int v : s.values) values.put(v);
        o.put("values", values);
        JSONArray hsl = new JSONArray();
        for (int v : s.hsl) hsl.put(v);
        o.put("hsl", hsl);
        JSONArray curve = new JSONArray();
        for (int v : s.curve) curve.put(v);
        o.put("curve", curve);
        return o;
    }

    private static EditState read(JSONObject o) {
        if (o == null) return null;
        JSONArray values = o.optJSONArray("values");
        if (values == null || values.length() != EditState.TOOLS.length) return null;
        EditState s = new EditState();
        s.style = clamp(o.optInt("style"), 0, EditState.STYLES.length - 1);
        s.tone = clamp(o.optInt("tone"), -100, 100);
        s.color = clamp(o.optInt("color"), -100, 100);
        s.strength = clamp(o.optInt("strength", 100), 0, 100);
        s.filter = clamp(o.optInt("filter"), 0, EditState.FILTERS.length - 1);
        s.filterStrength = clamp(o.optInt("filterStrength", 100), 0, 100);
        for (int i = 0; i < s.values.length; i++) {
            s.values[i] = clamp(values.optInt(i), i < 11 ? -100 : 0, 100);
        }
        JSONArray hsl = o.optJSONArray("hsl");
        if (hsl != null && hsl.length() == s.hsl.length) {
            for (int i = 0; i < s.hsl.length; i++) s.hsl[i] = clamp(hsl.optInt(i), -100, 100);
        }
        JSONArray curve = o.optJSONArray("curve");
        if (curve != null && curve.length() == s.curve.length) {
            for (int i = 0; i < s.curve.length; i++) s.curve[i] = clamp(curve.optInt(i), 0, 255);
        }
        return s;
    }

    private static int clamp(int x, int lo, int hi) {
        return Math.max(lo, Math.min(hi, x));
    }
}