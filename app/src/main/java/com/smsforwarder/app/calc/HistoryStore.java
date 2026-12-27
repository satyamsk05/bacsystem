package com.smsforwarder.app.calc;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Lightweight local storage for recent calculator calculations (max 50 items).
 */
public final class HistoryStore {

    private static final String PREFS_NAME = "calc_history";
    private static final String KEY_ITEMS = "items_json";
    private static final int MAX_ITEMS = 50;

    private final SharedPreferences prefs;

    public HistoryStore(Context context) {
        this.prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public void add(String expression, String result) {
        if (expression == null || result == null) {
            return;
        }
        String expr = expression.trim();
        String res = result.trim();
        if (expr.isEmpty() || res.isEmpty() || "Error".equals(res)) {
            return;
        }
        List<Entry> items = getEntries();
        if (!items.isEmpty() && expr.equals(items.get(0).expression) && res.equals(items.get(0).result)) {
            return;
        }
        items.add(0, new Entry(expr, res));
        while (items.size() > MAX_ITEMS) {
            items.remove(items.size() - 1);
        }
        save(items);
    }

    public List<Entry> getEntries() {
        List<Entry> list = new ArrayList<>();
        String raw = prefs.getString(KEY_ITEMS, "[]");
        try {
            JSONArray array = new JSONArray(raw);
            for (int i = 0; i < array.length(); i++) {
                JSONObject obj = array.optJSONObject(i);
                if (obj == null) continue;
                String expr = obj.optString("e", "");
                String res = obj.optString("r", "");
                if (!expr.isEmpty() && !res.isEmpty()) {
                    list.add(new Entry(expr, res));
                }
            }
        } catch (JSONException ignored) {
            // Return empty list on corrupt JSON.
        }
        return list;
    }

    public void clear() {
        prefs.edit().remove(KEY_ITEMS).apply();
    }

    private void save(List<Entry> items) {
        JSONArray array = new JSONArray();
        for (Entry item : items) {
            try {
                JSONObject obj = new JSONObject();
                obj.put("e", item.expression);
                obj.put("r", item.result);
                array.put(obj);
            } catch (JSONException ignored) {
                // Skip invalid entry.
            }
        }
        prefs.edit().putString(KEY_ITEMS, array.toString()).apply();
    }

    public static final class Entry {
        public final String expression;
        public final String result;

        public Entry(String expression, String result) {
            this.expression = expression;
            this.result = result;
        }
    }
}
