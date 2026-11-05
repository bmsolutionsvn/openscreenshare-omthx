package io.github.bachtam2001.breadomtscreen.settings;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

/** Named sets of settings, stored as one JSON object keyed by name. Insertion order is the list order. */
public final class Presets {

    private final LinkedHashMap<String, StreamSettings> byName = new LinkedHashMap<>();

    /** Null or garbage gives an empty set; an unknown field inside a preset takes its default. */
    public static Presets parse(String json, String defaultName) {
        Presets presets = new Presets();
        if (json == null) return presets;
        final JSONObject root;
        try {
            root = new JSONObject(json);
        } catch (JSONException e) {
            return presets;
        }
        java.util.Iterator<String> keys = root.keys();
        while (keys.hasNext()) {
            String name = keys.next();
            JSONObject o = root.optJSONObject(name);
            if (o != null) presets.put(name, StreamSettings.fromJson(o, name));
        }
        return presets;
    }

    public String toJson() {
        JSONObject root = new JSONObject();
        try {
            for (String name : byName.keySet()) {
                root.put(name, byName.get(name).toJson());
            }
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        return root.toString();
    }

    public void put(String name, StreamSettings settings) {
        byName.put(name, settings);
    }

    public void remove(String name) {
        byName.remove(name);
    }

    public List<String> names() {
        return new ArrayList<>(byName.keySet());
    }

    public StreamSettings get(String name) {
        return byName.get(name);
    }
}