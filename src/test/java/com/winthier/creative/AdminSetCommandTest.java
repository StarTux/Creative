package com.winthier.creative;

import org.junit.Test;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class AdminSetCommandTest {
    @Test
    public void testIsJsonObject() {
        assertTrue(AdminSetCommand.isJsonObject("{}"));
        assertTrue(AdminSetCommand.isJsonObject("{\"layers\":[{\"block\":\"minecraft:dirt\",\"height\":2}]}"));
        // Superflat presets from before 1.13
        assertFalse(AdminSetCommand.isJsonObject("3;minecraft:bedrock,2*minecraft:dirt;minecraft:plains"));
        assertFalse(AdminSetCommand.isJsonObject("{layers:[]}"));
        assertFalse(AdminSetCommand.isJsonObject("{} {}"));
        assertFalse(AdminSetCommand.isJsonObject("[]"));
        assertFalse(AdminSetCommand.isJsonObject("null"));
        assertFalse(AdminSetCommand.isJsonObject("1"));
        assertFalse(AdminSetCommand.isJsonObject(""));
    }
}
