package com.you.vienkeyboard;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

public class AutoCorrect {
    private static final Map<String, String> EN = new HashMap<>();
    private static final Map<String, String> VI = new HashMap<>();

    static {
        // English common typos
        put(EN, "teh", "the");
        put(EN, "hte", "the");
        put(EN, "adn", "and");
        put(EN, "recieve", "receive");
        put(EN, "recieved", "received");
        put(EN, "reciever", "receiver");
        put(EN, "definately", "definitely");
        put(EN, "seperate", "separate");
        put(EN, "occured", "occurred");
        put(EN, "occurence", "occurrence");
        put(EN, "untill", "until");
        put(EN, "wich", "which");
        put(EN, "thier", "their");
        put(EN, "freind", "friend");
        put(EN, "wierd", "weird");
        put(EN, "adress", "address");
        put(EN, "alot", "a lot");
        put(EN, "dont", "don't");
        put(EN, "cant", "can't");
        put(EN, "wont", "won't");
        put(EN, "im", "I'm");
        put(EN, "ive", "I've");
        put(EN, "youre", "you're");
        put(EN, "theyre", "they're");
        put(EN, "didnt", "didn't");
        put(EN, "doesnt", "doesn't");
        put(EN, "isnt", "isn't");
        put(EN, "wasnt", "wasn't");
        put(EN, "couldnt", "couldn't");
        put(EN, "shouldnt", "shouldn't");
        put(EN, "wouldnt", "wouldn't");
        put(EN, "becuase", "because");
        put(EN, "tomorow", "tomorrow");
        put(EN, "tommorow", "tomorrow");
        put(EN, "enviroment", "environment");
        put(EN, "goverment", "government");
        put(EN, "neccessary", "necessary");
        put(EN, "accomodate", "accommodate");
        put(EN, "begining", "beginning");
        put(EN, "comming", "coming");

        // Vietnamese common shortcuts/typos (Telex-era habits)
        put(VI, "ko", "không");
        put(VI, "khong", "không");
        put(VI, "k", "không");
        put(VI, "dc", "được");
        put(VI, "duoc", "được");
        put(VI, "dk", "được");
        put(VI, "ng", "người");
        put(VI, "nguoi", "người");
        put(VI, "trc", "trước");
        put(VI, "tr", "trang");
        put(VI, "bn", "bao nhiêu");
        put(VI, "bnh", "bao nhiêu");
        put(VI, "nha", "nhà");
        put(VI, "ntn", "như thế nào");
        put(VI, "vs", "với");
        put(VI, "j", "gì");
        put(VI, "mk", "mình");
        put(VI, "mik", "mình");
        put(VI, "bnhiu", "bao nhiêu");
        put(VI, "h", "giờ");
        put(VI, "r", "rồi");
        put(VI, "cx", "cũng");
        put(VI, "lm", "làm");
        put(VI, "tks", "thanks");
        put(VI, "cam on", "cảm ơn");
        put(VI, "thanks", "cảm ơn");
    }

    private static void put(Map<String, String> map, String k, String v) { map.put(k, v); }

    public static String correct(String word, boolean vietnamese) {
        if (word == null || word.isEmpty()) return null;
        String lower = word.toLowerCase(Locale.ROOT);
        Map<String, String> map = vietnamese ? VI : EN;
        String repl = map.get(lower);
        if (repl == null) {
            // also try english map in vi mode? no.
            // try without stripping punctuation (we get called with clean word)
            return null;
        }
        if (repl.equals(lower)) return null;
        return matchCase(word, repl);
    }

    private static String matchCase(String original, String replacement) {
        if (original.isEmpty()) return replacement;
        boolean allUpper = true;
        boolean firstUpper = Character.isUpperCase(original.charAt(0)) || isVnUpper(original.charAt(0));
        for (int i = 0; i < original.length(); i++) {
            char c = original.charAt(i);
            if (Character.isLetter(c) && !Character.isUpperCase(c) && !isVnUpper(c)) { allUpper = false; break; }
        }
        // detect if original has any letter
        boolean hasLetter = false;
        for (int i=0;i<original.length();i++) if (Character.isLetter(original.charAt(i)) || isVnLetter(original.charAt(i))) { hasLetter=true; break; }
        if (!hasLetter) return replacement;

        if (allUpper && original.length() > 1) {
            return toUpperStr(replacement);
        }
        if (firstUpper) {
            return upperFirst(replacement);
        }
        return replacement;
    }

    private static boolean isVnUpper(char c) { return "ĂÂĐÊÔƠƯÁÀẢÃẠẮẰẲẴẶẤẦẨẪẬÉÈẺẼẸẾỀỂỄỆÍÌỈĨỊÓÒỎÕỌỐỒỔỖỘỚỜỞỠỢÚÙỦŨỤỨỪỬỮỰÝỲỶỸỴ".indexOf(c) >= 0; }
    private static boolean isVnLetter(char c) { return isVnUpper(c) || "ăâđêôơưáàảãạắằẳẵặấầẩẫậéèẻẽẹếềểễệíìỉĩịóòỏõọốồổỗộớờởỡợúùủũụứừửữựýỳỷỹỵ".indexOf(c) >= 0; }

    private static String toUpperStr(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) sb.append(TelexEngine.toUpperStr(String.valueOf(s.charAt(i))));
        // simpler
        StringBuilder sb2 = new StringBuilder();
        for (int i=0;i<s.length();i++) {
            char c = s.charAt(i);
            String up = TelexEngine.toUpperStr(String.valueOf(c));
            sb2.append(up);
        }
        return sb2.toString();
    }

    private static String upperFirst(String s) {
        if (s.isEmpty()) return s;
        return TelexEngine.toUpperStr(String.valueOf(s.charAt(0))) + s.substring(1);
    }
}
