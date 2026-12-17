package com.example.http.dao;

import java.util.HashMap;
import java.util.Map;

public class JsonNode {
    private Map<String, Object> data = new HashMap<>();

    public boolean has(String key) {
        return data.containsKey(key);
    }

    public String asText() {
        return data.toString();
    }

    public String get(String key) {
        Object value = data.get(key);
        return value != null ? value.toString() : null;
    }

    public int asInt() {
        try {
            return Integer.parseInt(asText());
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
