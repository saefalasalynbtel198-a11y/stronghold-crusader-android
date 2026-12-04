package io.github.saefalasalynbtel198.shcport.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Box64 untranslatable-instruction lines in the game log (0.9.1). */
public class Box64LogDigestTest {
    @Test
    public void countsAndGroupsMissingOpcodes() {
        String log = "0024:trace:loaddll:build_module Loaded L\"D:\\\\Stronghold Crusader.exe\" at 00400000: native\n"
                + "0x401234: Dynarec stopped because of x86 Opcode 0F 0B ud2 => Stronghold Crusader.exe+1234\n"
                + "0x405678: Dynarec stopped because of x86 Opcode 0F 0B ud2 => Stronghold Crusader.exe+5678\n"
                + "0x7f00: Dynarec stopped because of x64 Opcode C4 E2 79 vpbroadcastb\n";
        String d = Box64LogDigest.missingOpcodes(log, 10);
        assertTrue(d, d.startsWith("3 line(s), 2 distinct"));
        assertTrue(d, d.contains("2 × x86 Opcode 0F 0B ud2"));
        assertTrue(d, d.contains("1 × x64 Opcode C4 E2 79 vpbroadcastb"));
    }

    @Test
    public void noneAndLimit() {
        assertEquals("none in the log", Box64LogDigest.missingOpcodes("err:x\nfoo\n", 10));
        assertEquals("no log", Box64LogDigest.missingOpcodes(null, 10));
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 5; i++) b.append("0x1: Dynarec stopped because of x86 Opcode ").append(i).append('\n');
        assertTrue(Box64LogDigest.missingOpcodes(b.toString(), 2).endsWith("\n  …"));
    }
}
