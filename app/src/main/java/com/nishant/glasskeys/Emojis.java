package com.nishant.glasskeys;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class Emojis {
    public static final String[] TABS = {"🕘", "😀", "👋", "❤️", "🎉", "🐶", "🍕", "✈️", "💡", "✅", "🇮🇳", "ツ"};
    public static final int KAOMOJI_TAB = 11;

    /** Text faces, for when an emoji is too much. Separated by | (they contain spaces). */
    private static final String KAOMOJI =
            "(◕‿◕)|(｡◕‿◕｡)|(◠‿◠)|(＾▽＾)|(≧◡≦)|(✿◠‿◠)|ʕ•ᴥ•ʔ|(ᵔᴥᵔ)|(=^･ω･^=)|٩(◕‿◕)۶|ヽ(•‿•)ノ|＼(^o^)／|(ﾉ◕ヮ◕)ﾉ*:･ﾟ✧|"
            + "(☞ﾟヮﾟ)☞|☜(ﾟヮﾟ☜)|(•̀ᴗ•́)و|ᕦ(ò_óˇ)ᕤ|(˘ ³˘)♥|(づ｡◕‿‿◕｡)づ|(っ˘ω˘ς)|♡(ˊᵕˋ)♡|(´｡• ᵕ •｡`)♡|( ˘ ³˘)♥|(✧ω✧)|"
            + "(¬‿¬)|(￣ー￣)|( ͡° ͜ʖ ͡°)|(ಠ_ಠ)|(ಥ﹏ಥ)|(╥﹏╥)|(T_T)|(；￣Д￣)|(°ロ°)|(⊙_⊙)|(・_・;)|(－‸ლ)|(¯\\_(ツ)_/¯)|"
            + "¯\\_(ツ)_/¯|(╯°□°)╯︵ ┻━┻|┬─┬ノ( º _ ºノ)|(ง'̀-'́)ง|(҂◡_◡)|(￣^￣)ゞ|(〃＾▽＾〃)|(ᗒᗨᗕ)|(•ө•)♡|"
            + "(っ´▽`)っ|(*^‿^*)|(^_^)v|(^_−)☆|(≧▽≦)|o(≧▽≦)o|(ﾉ´ヮ`)ﾉ*: ･ﾟ|( ´ ▽ ` )ﾉ|(~˘▾˘)~|♪(´ε` )|"
            + "(ᴗ˳ᴗ)|(－_－) zzZ|(๑˃ᴗ˂)ﻭ|(ง •̀_•́)ง|(*≧ω≦)|ψ(｀∇´)ψ|(◡ ‿ ◡ ✿)|(✯◡✯)|(^人^)|🙏(^_^)";

    // ---- skin tones: the phone's emoji font says which emoji take one
    public static final String[] TONES = {"", "\uD83C\uDFFB", "\uD83C\uDFFC", "\uD83C\uDFFD", "\uD83C\uDFFE", "\uD83C\uDFFF"};
    private static final android.graphics.Paint TP = new android.graphics.Paint();
    private static final java.util.Map<String, Boolean> TONEABLE = new java.util.HashMap<>();

    private static String base(String e) { return e.replace("\uFE0F", ""); }

    /** True for 👋 👍 🙏 and other people/hand emoji that come in skin tones. */
    public static boolean takesTone(String e) {
        if (e == null || e.isEmpty() || e.contains("\u200D")) return false;
        Boolean b = TONEABLE.get(e);
        if (b == null) {
            String s = base(e);
            b = s.codePointCount(0, s.length()) == 1 && TP.hasGlyph(s + TONES[1]);
            TONEABLE.put(e, b);
        }
        return b;
    }

    public static String withTone(String e, int tone) {
        if (tone <= 0 || tone >= TONES.length || !takesTone(e)) return e;
        return base(e) + TONES[tone];
    }

    private static final String[] DATA = {
        // 0 recents: filled at runtime
        "",
        // 1 smileys
        "😀 😃 😄 😁 😆 😅 🤣 😂 🙂 🙃 😉 😊 😇 🥰 😍 🤩 😘 😗 ☺️ 😚 😙 🥲 😋 😛 😜 🤪 😝 🤑 🤗 🤭 🤫 🤔 🤐 🤨 😐 😑 😶 😏 😒 🙄 😬 😮‍💨 🤥 😌 😔 😪 🤤 😴 😷 🤒 🤕 🤢 🤮 🤧 🥵 🥶 🥴 😵 🤯 🤠 🥳 🥸 😎 🤓 🧐 😕 😟 🙁 ☹️ 😮 😯 😲 😳 🥺 🥹 😦 😧 😨 😰 😥 😢 😭 😱 😖 😣 😞 😓 😩 😫 🥱 😤 😡 😠 🤬 😈 👿 💀 ☠️ 💩 🤡 👹 👺 👻 👽 👾 🤖 😺 😸 😹 😻 😼 😽 🙀 😿 😾 🙈 🙉 🙊",
        // 2 people & gestures
        "👋 🤚 🖐️ ✋ 🖖 👌 🤌 🤏 ✌️ 🤞 🫰 🤟 🤘 🤙 👈 👉 👆 🖕 👇 ☝️ 🫵 👍 👎 ✊ 👊 🤛 🤜 👏 🙌 🫶 👐 🤲 🤝 🙏 ✍️ 💅 🤳 💪 🦾 🧠 👀 👁️ 👅 👄 🫦 👶 🧒 👦 👧 🧑 👱 👨 🧔 👩 🧓 👴 👵 🙍 🙎 🙅 🙆 💁 🙋 🧏 🙇 🤦 🤷 👮 🕵️ 💂 👷 🤴 👸 👳 👲 🧕 🤵 👰 🤰 🤱 👼 🎅 🤶 🦸 🦹 🧙 🧚 🧛 🧜 🧝 💆 💇 🚶 🧍 🧎 🏃 💃 🕺 👯 🧖 🧘 👭 👫 👬 💏 💑 👪",
        // 3 hearts & feelings
        "❤️ 🧡 💛 💚 💙 💜 🖤 🤍 🤎 💔 ❤️‍🔥 ❤️‍🩹 ❣️ 💕 💞 💓 💗 💖 💘 💝 💟 ♥️ 💯 💢 💥 💫 💦 💨 🕳️ 💬 👁️‍🗨️ 🗨️ 🗯️ 💭 💤 🔥 ✨ 🌟 ⭐ 💋 💌",
        // 4 party & celebration (NRRL favourites)
        "🎉 🎊 🎈 🎂 🍰 🧁 🎁 🎀 🪅 🪩 🎆 🎇 🧨 ✨ 🎃 🎄 🎋 🎍 🎎 🎏 🎐 🎑 🧧 🪔 🕯️ 🥂 🍾 🎵 🎶 🎤 🎧 🎷 🎸 🥁 🎺 🎻 🪘 💐 🌹 🌸 🌺 🌼 🌷 💍 👑 🎩 🎭 🎪 🎟️ 🎫 🏆 🥇 🎖️ 📸 🎥 🪄 🤹 🎯 🎲 🧸 🪁 🪀",
        // 5 animals & nature
        "🐶 🐱 🐭 🐹 🐰 🦊 🐻 🐼 🐨 🐯 🦁 🐮 🐷 🐸 🐵 🐔 🐧 🐦 🐤 🦆 🦅 🦉 🦇 🐺 🐗 🐴 🦄 🐝 🐛 🦋 🐌 🐞 🐜 🐢 🐍 🦎 🐙 🦑 🦀 🐠 🐟 🐬 🐳 🐋 🦈 🐊 🐅 🐆 🦓 🦍 🐘 🦒 🐪 🐄 🐎 🐖 🐑 🐐 🦌 🐕 🐈 🐓 🦚 🦜 🕊️ 🐇 🐿️ 🌵 🎄 🌲 🌳 🌴 🌱 🌿 ☘️ 🍀 🍃 🍂 🍁 🍄 🌾 💐 🌷 🌹 🥀 🌺 🌸 🌼 🌻 🌞 🌝 🌛 🌙 🌎 🪐 ⭐ ⚡ 🔥 🌈 ☀️ ⛅ ☁️ 🌧️ ⛈️ ❄️ ☃️ 💧 🌊",
        // 6 food & drink
        "🍏 🍎 🍐 🍊 🍋 🍌 🍉 🍇 🍓 🫐 🍈 🍒 🍑 🥭 🍍 🥥 🥝 🍅 🍆 🥑 🥦 🥬 🥒 🌶️ 🫑 🌽 🥕 🧄 🧅 🥔 🍠 🥐 🍞 🥖 🥨 🧀 🥚 🍳 🧈 🥞 🧇 🍗 🍖 🌭 🍔 🍟 🍕 🥪 🌮 🌯 🥗 🍝 🍜 🍲 🍛 🍣 🍱 🥟 🍤 🍙 🍚 🍘 🍥 🍢 🍡 🍧 🍨 🍦 🥧 🧁 🍰 🎂 🍮 🍭 🍬 🍫 🍿 🍩 🍪 🥜 🍯 🥛 ☕ 🍵 🧃 🥤 🧋 🍶 🍺 🍻 🥂 🍷 🥃 🍸 🍹 🧊",
        // 7 travel & places
        "🚗 🚕 🚙 🚌 🚎 🏎️ 🚓 🚑 🚒 🚐 🛻 🚚 🚛 🚜 🏍️ 🛵 🚲 🛴 🛺 🚨 🚔 🚍 🚘 🚖 ✈️ 🛫 🛬 🚀 🛸 🚁 ⛵ 🚤 🛳️ 🚢 ⚓ 🚆 🚄 🚅 🚇 🚉 ⛽ 🚧 🚦 🗺️ 🗿 🗽 🗼 🏰 🏯 🏟️ 🎡 🎢 🎠 ⛲ 🏖️ 🏝️ 🏜️ 🌋 ⛰️ 🏔️ 🗻 🏕️ 🏠 🏡 🏘️ 🏗️ 🏭 🏢 🏬 🏣 🏥 🏦 🏨 🏪 🏫 🏩 💒 🏛️ ⛪ 🕌 🛕 🕍 🕋 ⛩️ 🌅 🌄 🌠 🎇 🎆 🌇 🌆 🏙️ 🌃 🌌 🌉 🌁",
        // 8 objects
        "⌚ 📱 💻 ⌨️ 🖥️ 🖨️ 🖱️ 💽 💾 💿 📷 📹 🎥 📞 ☎️ 📺 📻 🎙️ ⏰ ⏳ 🔋 🔌 💡 🔦 🕯️ 🧯 💸 💵 💴 💶 💷 🪙 💰 💳 💎 ⚖️ 🧰 🔧 🔨 ⚒️ 🛠️ 🔩 ⚙️ 🧱 ⛓️ 🧲 🔫 💣 🔪 🗡️ 🛡️ 🔮 📿 🧿 💈 🔭 🔬 💊 💉 🩹 🧬 🌡️ 🧹 🧺 🧻 🚽 🛁 🧼 🪥 🧽 🔑 🗝️ 🚪 🛋️ 🛏️ 🧸 🖼️ 🛍️ 🛒 🎁 🎈 📦 📫 📮 📜 📃 📄 📑 🧾 📊 📈 📉 🗒️ 📆 📅 📇 🗃️ 🗳️ 🗄️ 📋 📁 📂 🗞️ 📰 📓 📔 📒 📕 📗 📘 📙 📚 📖 🔖 🔗 📎 📐 📏 📌 📍 ✂️ 🖊️ 🖋️ ✒️ 🖌️ 🖍️ 📝 ✏️ 🔍 🔎 🔏 🔐 🔒 🔓",
        // 9 symbols
        "✅ ☑️ ✔️ ❌ ❎ ➕ ➖ ➗ ✖️ 🟰 ♾️ ‼️ ⁉️ ❓ ❔ ❕ ❗ 〰️ 💱 💲 ⚕️ ♻️ ⚜️ 🔱 📛 🔰 ⭕ 🛑 ⛔ 📵 🚫 🔞 ⚠️ 🚸 🔅 🔆 🔴 🟠 🟡 🟢 🔵 🟣 🟤 ⚫ ⚪ 🟥 🟧 🟨 🟩 🟦 🟪 🟫 ⬛ ⬜ 🔶 🔷 🔸 🔹 🔺 🔻 💠 🔘 🔳 🔲 ▶️ ⏸️ ⏹️ ⏺️ ⏭️ ⏮️ ⏩ ⏪ 🔀 🔁 🔂 ◀️ 🔼 🔽 ➡️ ⬅️ ⬆️ ⬇️ ↗️ ↘️ ↙️ ↖️ ↕️ ↔️ ↪️ ↩️ ⤴️ ⤵️ 🔃 🔄 🆗 🆕 🆒 🆓 🆙 🆚 🔝 🔜 🔛 🔚 🔙 ™️ ©️ ®️ #️⃣ *️⃣ 0️⃣ 1️⃣ 2️⃣ 3️⃣ 4️⃣ 5️⃣ 6️⃣ 7️⃣ 8️⃣ 9️⃣ 🔟 🕉️ ☸️ ☪️ ✝️ ☮️ ☯️ 🪯 ♈ ♉ ♊ ♋ ♌ ♍ ♎ ♏ ♐ ♑ ♒ ♓",
        // 10 flags
        "🇮🇳 🏳️ 🏴 🏁 🚩 🏳️‍🌈 🇺🇸 🇬🇧 🇦🇪 🇸🇦 🇶🇦 🇰🇼 🇴🇲 🇸🇬 🇲🇾 🇹🇭 🇮🇩 🇯🇵 🇰🇷 🇨🇳 🇳🇵 🇧🇩 🇱🇰 🇵🇰 🇦🇫 🇦🇺 🇳🇿 🇨🇦 🇲🇽 🇧🇷 🇦🇷 🇫🇷 🇩🇪 🇮🇹 🇪🇸 🇵🇹 🇳🇱 🇧🇪 🇨🇭 🇸🇪 🇳🇴 🇩🇰 🇫🇮 🇮🇪 🇷🇺 🇺🇦 🇹🇷 🇪🇬 🇿🇦 🇳🇬 🇰🇪",
    };

    public static List<String> tab(int i, Prefs prefs) {
        if (i == 0) return prefs.recentEmoji();
        if (i == KAOMOJI_TAB) return new ArrayList<>(Arrays.asList(KAOMOJI.split("\\|")));
        List<String> out = new ArrayList<>(Arrays.asList(DATA[i].split(" ")));
        int tone = prefs.integer("skintone", 0);
        if (tone > 0 && (i == 1 || i == 2 || i == 4)) for (int k = 0; k < out.size(); k++) out.set(k, withTone(out.get(k), tone));
        return out;
    }
}
