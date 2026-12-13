package com.nishant.glasskeys;

/** Unicode letter styles for captions and bios: 𝗕𝗼𝗹𝗱, 𝓢𝓬𝓻𝓲𝓹𝓽, 𝔻𝕠𝕦𝕓𝕝𝕖 … (work anywhere text works). */
final class FancyText {
    static final String[] NAMES = {"Bold", "Serif", "Italic", "Script", "Double", "Mono", "Bubble", "Small caps", "Wide"};

    // {A, a, 0} starts in the Unicode blocks; -1 = keep plain
    private static final int[][] BASE = {
            {0x1D5D4, 0x1D5EE, 0x1D7EC},   // sans bold
            {0x1D400, 0x1D41A, 0x1D7CE},   // serif bold
            {0x1D608, 0x1D622, -1},        // sans italic
            {0x1D4D0, 0x1D4EA, -1},        // bold script
            {0x1D538, 0x1D552, 0x1D7D8},   // double-struck
            {0x1D670, 0x1D68A, 0x1D7F6},   // monospace
            {0x24B6, 0x24D0, -2},          // bubble (digits special)
            {-3, -3, -1},                  // small caps (table)
            {0xFF21, 0xFF41, 0xFF10},      // fullwidth
    };
    private static final String SMALL = "ᴀʙᴄᴅᴇꜰɢʜɪᴊᴋʟᴍɴᴏᴘǫʀꜱᴛᴜᴠᴡxʏᴢ";

    /** Restyles every letter and digit in s; anything else is kept. */
    static String apply(String s, int style) {
        if (style < 0 || style >= BASE.length) return s;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            i += Character.charCount(cp);
            sb.appendCodePoint(map(cp, style));
        }
        return sb.toString();
    }

    private static int map(int c, int style) {
        int[] b = BASE[style];
        if (c >= 'A' && c <= 'Z') {
            if (b[0] == -3) return SMALL.charAt(c - 'A');
            if (style == 4) {   // double-struck capitals that live elsewhere
                switch (c) { case 'C': return 0x2102; case 'H': return 0x210D; case 'N': return 0x2115; case 'P': return 0x2119;
                    case 'Q': return 0x211A; case 'R': return 0x211D; case 'Z': return 0x2124; }
            }
            return b[0] + (c - 'A');
        }
        if (c >= 'a' && c <= 'z') {
            if (b[1] == -3) return SMALL.charAt(c - 'a');
            return b[1] + (c - 'a');
        }
        if (c >= '0' && c <= '9') {
            if (b[2] == -1) return c;
            if (b[2] == -2) return c == '0' ? 0x24EA : 0x2460 + (c - '1');
            return b[2] + (c - '0');
        }
        if (style == 8 && c == ' ') return 0x3000;
        return c;
    }

    /** Back to plain letters (so a styled word can be restyled). */
    static String plain(String s) {
        StringBuilder sb = new StringBuilder();
        outer:
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            i += Character.charCount(cp);
            for (int st = 0; st < BASE.length; st++)
                for (char ch : "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789".toCharArray())
                    if (map(ch, st) == cp && cp != ch) { sb.append(ch); continue outer; }
            sb.appendCodePoint(cp == 0x3000 ? ' ' : cp);
        }
        return sb.toString();
    }

    private FancyText() { }
}
