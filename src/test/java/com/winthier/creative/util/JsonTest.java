package com.winthier.creative.util;

import org.junit.Test;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class JsonTest {
    @Test
    public void testIsObject() {
        assertTrue(Json.isObject("{}"));
        assertTrue(Json.isObject("{\"layers\":[{\"block\":\"minecraft:dirt\",\"height\":2}]}"));
        // Superflat presets from before 1.13
        assertFalse(Json.isObject("3;minecraft:bedrock,2*minecraft:dirt;minecraft:plains"));
        assertFalse(Json.isObject("{layers:[]}"));
        assertFalse(Json.isObject("{} {}"));
        assertFalse(Json.isObject("[]"));
        assertFalse(Json.isObject("null"));
        assertFalse(Json.isObject("1"));
        assertFalse(Json.isObject(""));
    }
}
