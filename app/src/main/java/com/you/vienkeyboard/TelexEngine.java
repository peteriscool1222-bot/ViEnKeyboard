package com.you.vienkeyboard;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Telex Vietnamese engine (ported + fixed from original app).
 * Handles tones (s f r x j), circumflex/breve/horn (aa ee oo dd aw ow uw w), and 'z' to remove tone.
 */
public class TelexEngine {
    private static final Map<Character, Integer> TONE_KEYS = new HashMap<>();
    private static final Map<Character, String> VOWEL_TONE_TABLE = new HashMap<>();
    private static final Map<Character, Character> BASE_VOWEL = new HashMap<>();
    // Valid vowel clusters for tone placement (lowercase base forms)
    private static final Set<String> VALID_CLUSTERS = new HashSet<>(Arrays.asList(
            "a","ă","â","e","ê","i","o","ô","ơ","u","ư","y",
            "ai","ao","au","ay","âu","ây","eo","êu","ia","iê","iu","oa","oă","oe","oi","ôi","ơi",
            "ua","uê","ui","uo","uô","uy","uâ","ưa","ưi","ưo","ưu","ươ","uơ","yê",
            "oai","oay","uây","uôi","ươi","ươu","iêu","yêu","uya","uyu","uyê","oeo"
    ));

    static {
        TONE_KEYS.put('s', 1); // sắc
        TONE_KEYS.put('f', 2); // huyền
        TONE_KEYS.put('r', 3); // hỏi
        TONE_KEYS.put('x', 4); // ngã
        TONE_KEYS.put('j', 5); // nặng

        VOWEL_TONE_TABLE.put('a', "aáàảãạ");
        VOWEL_TONE_TABLE.put('ă', "ăắằẳẵặ");
        VOWEL_TONE_TABLE.put('â', "âấầẩẫậ");
        VOWEL_TONE_TABLE.put('e', "eéèẻẽẹ");
        VOWEL_TONE_TABLE.put('ê', "êếềểễệ");
        VOWEL_TONE_TABLE.put('i', "iíìỉĩị");
        VOWEL_TONE_TABLE.put('o', "oóòỏõọ");
        VOWEL_TONE_TABLE.put('ô', "ôốồổỗộ");
        VOWEL_TONE_TABLE.put('ơ', "ơớờởỡợ");
        VOWEL_TONE_TABLE.put('u', "uúùủũụ");
        VOWEL_TONE_TABLE.put('ư', "ưứừửữự");
        VOWEL_TONE_TABLE.put('y', "yýỳỷỹỵ");

        for (Map.Entry<Character, String> e : VOWEL_TONE_TABLE.entrySet()) {
            char base = e.getKey();
            String group = e.getValue();
            for (int i = 0; i < group.length(); i++) {
                BASE_VOWEL.put(group.charAt(i), base);
            }
        }
    }

    public static class Result {
        public final String text;
        public final boolean consumed; // true if engine produced composed text
        public Result(String text, boolean consumed) { this.text = text; this.consumed = consumed; }
    }

    public static char baseOf(char c) {
        Character b = BASE_VOWEL.get(c);
        return b != null ? b : c;
    }

    public static int toneOf(char c) {
        if (!BASE_VOWEL.containsKey(c)) return 0;
        char base = baseOf(c);
        String group = VOWEL_TONE_TABLE.get(base);
        if (group == null) return 0;
        return group.indexOf(c);
    }

    public static char withTone(char baseOrToned, int tone) {
        char base = baseOf(baseOrToned);
        String group = VOWEL_TONE_TABLE.get(base);
        if (group == null) return baseOrToned;
        if (tone < 0 || tone >= group.length()) tone = 0;
        return group.charAt(tone);
    }

    private static boolean isVowelBase(char c) {
        return VOWEL_TONE_TABLE.containsKey(baseOf(c));
    }

    private static boolean isHornOrBreve(char c) {
        char b = baseOf(c);
        return b == 'ă' || b == 'ơ' || b == 'ư';
    }

    private static boolean isCircumflex(char c) {
        char b = baseOf(c);
        return b == 'â' || b == 'ê' || b == 'ô';
    }

    private static List<Integer> vowelClusterIndices(List<Character> chars) {
        // find last contiguous vowel run (by base vowel membership)
        int end = chars.size() - 1;
        while (end >= 0 && !isVowelBase(chars.get(end))) end--;
        if (end < 0) return new ArrayList<>();
        int start = end;
        while (start >= 0 && isVowelBase(chars.get(start))) start--;
        start++;
        ArrayList<Integer> idx = new ArrayList<>();
        for (int i = start; i <= end; i++) {
            char b = baseOf(chars.get(i));
            Character prev = i > 0 ? chars.get(i - 1) : null;
            char next = (i + 1 < chars.size()) ? baseOf(chars.get(i + 1)) : 0;
            // 'qu' : u is not a vowel of cluster when followed by vowel
            boolean qu = (b == 'u' && prev != null && Character.toLowerCase(prev) == 'q' && next != 0 && VOWEL_TONE_TABLE.containsKey(next));
            // 'gi' : i is not vowel of cluster when followed by vowel
            boolean gi = (b == 'i' && prev != null && Character.toLowerCase(prev) == 'g' && next != 0 && VOWEL_TONE_TABLE.containsKey(next));
            if (!qu && !gi) idx.add(i);
        }
        return idx;
    }

    private static Integer tonePlacementIndex(List<Character> chars) {
        List<Integer> cluster = vowelClusterIndices(chars);
        if (cluster.isEmpty()) return null;
        // build base string to validate
        StringBuilder sb = new StringBuilder();
        for (int i : cluster) sb.append(baseOf(chars.get(i)));
        String baseStr = sb.toString();
        if (!VALID_CLUSTERS.contains(baseStr)) {
            // still try to place tone sensibly on last vowel
            // but only if we have some vowel
        }

        // if cluster is valid per rules or even if not, follow Vietnamese placement rules
        if (cluster.size() == 1) return cluster.get(0);

        // prefer vowel with circumflex
        for (int j = cluster.size() - 1; j >= 0; j--) {
            int i = cluster.get(j);
            if (isCircumflex(chars.get(i))) return i;
        }
        // prefer horn/breve (ư/ơ/ă) - special 'ươ' case: place on ơ
        ArrayList<Integer> hornBreve = new ArrayList<>();
        for (int i : cluster) if (isHornOrBreve(chars.get(i))) hornBreve.add(i);
        if (!hornBreve.isEmpty()) {
            // 'ươ' -> tone on ơ (the second one, which is ơ)
            boolean hasU = false, hasO = false;
            for (int i : hornBreve) {
                if (baseOf(chars.get(i)) == 'ư') hasU = true;
                if (baseOf(chars.get(i)) == 'ơ') hasO = true;
            }
            if (hasU && hasO) {
                // return index of ơ
                for (int j = hornBreve.size() - 1; j >= 0; j--) {
                    if (baseOf(chars.get(hornBreve.get(j))) == 'ơ') return hornBreve.get(j);
                }
            }
            // if only ư present in a cluster like "ưa/ươ"? prefer ư when it's the nucleus pattern
            return hornBreve.get(0);
        }
        // 3 vowels: middle, else second; 2 vowels: depends on ending
        if (cluster.size() == 3) return cluster.get(1);
        // 2-vowel nucleus (open syllable, no final consonant in our buffer):
        // - oa/oe/uy => tone on the second (hoà, khoè, thuý)
        // - ai/ao/au/ay/âu/ây/eo/êu/ia/iu/oi/ôi/ơi/ui/ua/ưa... => tone on the first
        // Special: "oa" nucleus is common; treat as second-vowel placement.
        if (cluster.size() == 2) {
            char b0 = baseOf(chars.get(cluster.get(0)));
            char b1 = baseOf(chars.get(cluster.get(1)));
            String pair = "" + b0 + b1;
            // second-vowel cases
            if (pair.equals("oa") || pair.equals("oe") || pair.equals("uy") || pair.equals("oă") || pair.equals("uê")) {
                return cluster.get(1);
            }
            // 'uo/uô/ươ' handled above via horn/circumflex; others default to first
            return cluster.get(0);
        }
        // 3 vowels: middle, else fallback last
        return cluster.get(cluster.size() - 1);
    }

    private static void normalizeUo(List<Character> chars) {
        // turn "uơ" into "ươ" (common Telex typing: uo+w / u+ow / duongw -> dương)
        // Scan whole buffer (not just end) because final consonants may follow (e.g. duongw).
        for (int i = 0; i < chars.size() - 1; i++) {
            char a = chars.get(i);
            char b = chars.get(i + 1);
            if (baseOf(a) == 'u' && !isHornOrBreve(a) && baseOf(b) == 'ơ') {
                // Skip "qu" context: in Vietnamese 'qu' the u is a consonant glide.
                if (i > 0 && Character.toLowerCase(chars.get(i - 1)) == 'q') continue;
                int tone = toneOf(b);
                // preserve any tone that was on u (rare) by moving to ơ if ơ has none
                int toneU = toneOf(a);
                if (tone == 0 && toneU != 0) tone = toneU;
                chars.set(i, withTone('ư', 0));
                chars.set(i + 1, withTone('ơ', tone));
            }
        }
    }

    /**
     * Transform a raw key buffer (typed chars, lowercase as typed for logic) into composed Vietnamese.
     * The buffer contains the characters the user typed in the current composing word.
     */
    public static String transform(String raw, boolean autoCapitalize) {
        ArrayList<Character> out = new ArrayList<>(raw.length());
        Character lastTransformKey = null; // tracks dd/aa/ee/oo/w repeat to undo

        for (int i = 0; i < raw.length(); i++) {
            char c = Character.toLowerCase(raw.charAt(i));
            Integer tone = TONE_KEYS.get(c);
            if (tone != null) {
                Integer pos = tonePlacementIndex(out);
                if (pos == null) {
                    out.add(c); // no vowel to put tone on, keep literal
                    lastTransformKey = null;
                } else {
                    // Avoid putting tones on certain final consonant clusters context: original blocked s/f/r/x/j after c,p,t,ch
                    // but our buffer may include them; check last char
                    char last = out.isEmpty() ? 0 : out.get(out.size() - 1);
                    boolean blockedFinal = (last == 'c' || last == 'p' || last == 't'
                            || (last == 'h' && out.size() >= 2 && out.get(out.size() - 2) == 'c'));
                    if (blockedFinal && tone >= 2 && tone <= 4) {
                        out.add(c);
                        lastTransformKey = null;
                    } else {
                        char cur = out.get(pos);
                        int curTone = toneOf(cur);
                        if (curTone == tone) {
                            // toggle off: remove tone, append the key literally
                            out.set(pos, withTone(cur, 0));
                            out.add(c);
                        } else {
                            // apply/replace tone
                            out.set(pos, withTone(baseOf(cur), tone));
                        }
                        lastTransformKey = null;
                    }
                }
                continue;
            }

            if (c == 'z') {
                // remove tone from last toned vowel
                int toneIdx = -1;
                for (int k = out.size() - 1; k >= 0; k--) {
                    if (toneOf(out.get(k)) != 0) { toneIdx = k; break; }
                }
                if (toneIdx >= 0) {
                    out.set(toneIdx, withTone(out.get(toneIdx), 0));
                } else {
                    out.add('z');
                }
                lastTransformKey = null;
                continue;
            }

            if (c == 'w') {
                List<Integer> cluster = vowelClusterIndices(out);
                // find last a/o/u in cluster
                Integer target = null;
                for (int k = cluster.size() - 1; k >= 0; k--) {
                    char b = baseOf(out.get(cluster.get(k)));
                    if (b == 'a' || b == 'o' || b == 'u') { target = cluster.get(k); break; }
                }
                // special case: standalone "u" at end preceded by nothing vowel-ish -> make ư
                if (target == null) {
                    out.add('w');
                    lastTransformKey = null;
                    continue;
                }

                char base = baseOf(out.get(target));
                char horned = (base == 'a') ? 'ă' : (base == 'o') ? 'ơ' : 'ư';

                // detect "ươ" toggle: if cluster forms u+ơ -> revert to uo + w
                if (cluster.size() == 2) {
                    int i0 = cluster.get(0);
                    int i1 = cluster.get(1);
                    char b0 = baseOf(out.get(i0));
                    char b1 = baseOf(out.get(i1));
                    if (b0 == 'ư' && b1 == 'ơ') {
                        out.set(i0, 'u');
                        out.set(i1, 'o');
                        out.add('w');
                        lastTransformKey = null;
                        continue;
                    }
                }

                // if already horned/breved, toggle off (but allow uo -> ươ upgrade)
                char cur = out.get(target);
                char curBase = baseOf(cur);
                if (curBase == 'ă' || curBase == 'ơ' || curBase == 'ư') {
                    // Special: plain 'uo' becomes 'ươ' when typing w (common quick Telex)
                    if (curBase == 'ơ') {
                        // if preceded by plain u, upgrade to ươ instead of toggling off
                        int pos = target;
                        if (pos > 0 && baseOf(out.get(pos - 1)) == 'u' && !isHornOrBreve(out.get(pos - 1))) {
                            int t = toneOf(out.get(pos));
                            out.set(pos - 1, withTone('ư', 0));
                            out.set(pos, withTone('ơ', t));
                            // re-place tone
                            for (int idx2 : vowelClusterIndices(out)) out.set(idx2, withTone(out.get(idx2), 0));
                            Integer pos2 = tonePlacementIndex(out);
                            if (pos2 != null) out.set(pos2, withTone(out.get(pos2), t));
                            lastTransformKey = null;
                            continue;
                        }
                    }
                    int t = toneOf(cur);
                    char plain = (curBase == 'ă') ? 'a' : (curBase == 'ơ') ? 'o' : 'u';
                    out.set(target, withTone(plain, t));
                    out.add('w');
                    lastTransformKey = null;
                    continue;
                }

                // apply horn/breve, preserve tone
                int existingTone = toneOf(out.get(target));
                // move any tone in cluster onto target after transform
                if (existingTone == 0) {
                    for (int idx : cluster) {
                        int t = toneOf(out.get(idx));
                        if (t != 0) { existingTone = t; out.set(idx, withTone(out.get(idx), 0)); break; }
                    }
                }
                out.set(target, withTone(horned, existingTone));
                normalizeUo(out);
                // re-place tone after shape change
                if (existingTone != 0) {
                    // clear tones then place properly
                    for (int idx2 : vowelClusterIndices(out)) out.set(idx2, withTone(out.get(idx2), 0));
                    Integer pos2 = tonePlacementIndex(out);
                    if (pos2 != null) out.set(pos2, withTone(out.get(pos2), existingTone));
                }
                lastTransformKey = null;
                continue;
            }

            if (c == 'a' || c == 'e' || c == 'o') {
                char circum = (c == 'a') ? 'â' : (c == 'e') ? 'ê' : 'ô';
                Character last = out.isEmpty() ? null : out.get(out.size() - 1);
                if (last != null && lastTransformKey != null && lastTransformKey == c && baseOf(last) == circum && isCircumflex(last)) {
                    // undo: was transformed by same key, revert (e.g. aaa -> aa)
                    out.set(out.size() - 1, c);
                    out.add(c);
                    lastTransformKey = null;
                } else if (last != null && baseOf(last) == c && !isCircumflex(last) && !isHornOrBreve(last)) {
                    // transform: aa->â, ee->ê, oo->ô (but keep tone)
                    int t = toneOf(last);
                    // but don't transform if it's part of 'oo' in 'book'? we only do when typing telex-style
                    normalizeUo(out);
                    out.set(out.size() - 1, withTone(circum, t));
                    lastTransformKey = c;
                } else {
                    normalizeUo(out);
                    out.add(c);
                    lastTransformKey = null;
                }
                continue;
            }

            if (c == 'd') {
                Character last = out.isEmpty() ? null : out.get(out.size() - 1);
                if (last != null && last == 'đ' && lastTransformKey != null && lastTransformKey == 'd') {
                    // dd after đ -> restore "dd"
                    out.set(out.size() - 1, 'd');
                    out.add('d');
                    lastTransformKey = null;
                } else if (last != null && last == 'd') {
                    // dd -> đ
                    out.set(out.size() - 1, 'đ');
                    lastTransformKey = 'd';
                } else {
                    out.add('d');
                    lastTransformKey = 'd';
                }
                continue;
            }

            // default: normal char
            normalizeUo(out);
            out.add(raw.charAt(i) == Character.toUpperCase(raw.charAt(i)) && !Character.isLetter(raw.charAt(i)) ? raw.charAt(i) : c);
            // but keep original non-letters as-is
            if (!Character.isLetter(raw.charAt(i))) {
                out.set(out.size() - 1, raw.charAt(i));
            }
            lastTransformKey = null;
        }

        // Build string
        StringBuilder sb = new StringBuilder(out.size());
        for (Character ch : out) sb.append(ch.charValue());

        String result = sb.toString();
        // Apply auto-capitalize (first letter)
        if (autoCapitalize && result.length() > 0) {
            char first = result.charAt(0);
            if (Character.isLowerCase(first) || isVietnameseLower(first)) {
                result = toUpper(first) + result.substring(1);
            }
        }
        return result;
    }

    private static boolean isVietnameseLower(char c) {
        return "ăâđêôơưáàảãạắằẳẵặấầẩẫậéèẻẽẹếềểễệíìỉĩịóòỏõọốồổỗộớờởỡợúùủũụứừửữựýỳỷỹỵ".indexOf(c) >= 0;
    }

    private static char toUpper(char c) {
        char u = Character.toUpperCase(c);
        if (u != c) return u;
        String lowers = "ăâđêôơưáàảãạắằẳẵặấầẩẫậéèẻẽẹếềểễệíìỉĩịóòỏõọốồổỗộớờởỡợúùủũụứừửữựýỳỷỹỵ";
        String uppers = "ĂÂĐÊÔƠƯÁÀẢÃẠẮẰẲẴẶẤẦẨẪẬÉÈẺẼẸẾỀỂỄỆÍÌỈĨỊÓÒỎÕỌỐỒỔỖỘỚỜỞỠỢÚÙỦŨỤỨỪỬỮỰÝỲỶỸỴ";
        int idx = lowers.indexOf(c);
        return idx >= 0 ? uppers.charAt(idx) : c;
    }

    public static String toUpperStr(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) sb.append(toUpper(s.charAt(i)));
        return sb.toString();
    }
}
