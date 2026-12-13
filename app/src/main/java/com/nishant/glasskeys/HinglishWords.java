package com.nishant.glasskeys;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Hindi written in English letters, as people really type it on WhatsApp. In English mode these count as
 * real words: no "corrections" into English, and they get completions, swipe and smart key picking.
 */
final class HinglishWords {
    private static final String EXTRA =
            "chahiye chaiye chahie mujhe mujhko tujhe tujhko humko hume hamein humein unhe unhone usne usko isko isse usse unse inse "
            + "yahan yaha wahan waha idhar udhar kidhar jidhar matlab bilkul pakka sahi galat thoda thodi thode zyada jyada dheere "
            + "baith baitho ruko ruk aaja aajao aaiye aaye aayi aaya bolna bolo bola boli bole sunna suno suna dekhna dekha dekhi "
            + "jaana jana aana lena dena rakh rakho rakha rakhna lelo dedo bhejdo kardo karde karke hogaya hogya hogayi hogyi "
            + "hojayega hojaega hojayegi chalega chalegi chalenge milenge milega milegi aayenge aaenge jayenge jaenge karunga "
            + "karungi dunga dungi lunga lungi bataunga bataungi aaunga aaungi jaunga jaungi hu hun hoon hain hai nahi nhi "
            + "yaar yr bhaiya didi bhabhi chacha chachi mama mami nana nani dada dadi bua mausi jiju sasural "
            + "khana paani pani chai nashta kapde ladka ladki bacche baccha bachche bachcha sabse kabhi sabhi hamesha shayad "
            + "mast badhiya bekar bakwas jhakaas zabardast ekdum bas bss arre arey abe oye acha accha achha theek thik "
            + "kaisa kaisi kaise kyun kyu kyunki isliye islie waise vaise aise jaise kitna kitni kitne kaun kon konsa konsi "
            + "kab kahan kaha kya kyaa haan han ji jee hmm haina nahin mat mere meri mera tera teri tere apna apni apne "
            + "unka unki unke uska uski uske iska iski iske hamara hamari hamare tumhara tumhari tumhare aapka aapki aapke "
            + "hoga hogi honge tha thi raha rahi rahe rha rhi rhe gaya gayi gaye gya gyi gye liya liye diya diye kiya kiye "
            + "karna karo karte karta karti karenge karein kariye kijiye dijiye bhejiye bataiye batao bata samjha samjhe samjho "
            + "pata maloom malum yaad bhool bhul chhod chodo chhodo pakad pakdo uthao utha khol kholo band karwa karwana "
            + "dukaan dukan saman samaan maal paisa paise rupaye kharcha kharid kharido becho bech bikri udhaar udhar hisaab hisab "
            + "jaldi turant abhi kal parso aaj subah shaam raat dopahar baje ghanta ghante mahina hafta saal "
            + "shaadi shadi sagai mehndi haldi baraat dulha dulhan janamdin mubarak badhai shubh shubhkamnaye dhanyavad shukriya "
            + "namaste namaskar pranam alvida phir fir firse dobara ekbar ekdam sach jhooth jhoot pyaar pyar dost dosti "
            + "khush khushi dukh pareshan tension mushkil aasan sasta mehnga mehenga naya nayi naye purana purani "
            + "bahut bohot bahot bhut kuch kuchh sab sabko sabka koi kisi kisko kuchbhi kahin kahi wala wali wale "
            + "lekin magar par aur ya agar toh to bhi hi sirf bas pehle baad saath bina andar bahar upar neeche niche samne peeche "
            + "gubbare gubbara sajawat decoration";

    static Set<String> all() {
        Set<String> s = new LinkedHashSet<>(Translit.romanWords());
        for (String w : EXTRA.split(" +")) if (w.matches("[a-z]{2,}")) s.add(w);
        return s;
    }

    private HinglishWords() { }
}
