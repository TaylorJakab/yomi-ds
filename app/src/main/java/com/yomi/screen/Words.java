package com.yomi.screen;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Japanese word boundaries, game vocabulary, and text preparation for the offline translator. */
final class Words {
    private static final String LABELS = "はじめから|New Game;つづきから,続きから|Continue;はじめる,始める|Start;さいしょから,最初から|Start Over;ニューゲーム|New Game;コンティニュー|Continue;はい|Yes;いいえ|No;やめる|Quit;もどる,戻る|Back;けってい,決定|Confirm;キャンセル|Cancel;つぎへ,次へ|Next;とじる,閉じる|Close;おわる,終わる,終了|Exit;スキップ|Skip;かくにん,確認|Confirm;選択|Select;えらぶ,選ぶ|Choose;セーブ,保存|Save;ロード|Load;セーブする|Save;ロードする|Load;データを消す|Delete Data;オートセーブ|Auto Save;きろく,記録|Record;レポート,レポートをかく|Save;せってい,設定,設定する|Settings;オプション|Options;タイトルへ,タイトルに戻る,タイトルへ戻る|Return to Title;そうさ,操作,操作方法|Controls;音量|Volume;言語|Language;ヘルプ|Help;チュートリアル|Tutorial;難易度|Difficulty;かんたん,イージー|Easy;ふつう,普通,ノーマル|Normal;むずかしい,難しい,ハード|Hard;どうぐ,道具,アイテム|Items;そうび,装備|Equip;まほう,魔法|Magic;じゅもん,呪文|Spells;とくぎ,特技|Skills;スキル|Skills;つよさ,ステータス|Status;さくせん,作戦|Tactics;ならびかえ,並び替え|Rearrange;もちもの,持ち物|Items;バッグ|Bag;だいじなもの,大事なもの|Key Items;ちず,地図,マップ|Map;ずかん,図鑑|Encyclopedia;クエスト|Quests;なかま,仲間|Party;てもち|Party;はなす,話す|Talk;しらべる,調べる|Examine;とびら|Door;つかう,使う|Use;すてる,捨てる|Discar"
            + "d;わたす,渡す|Give;みる,見る|View;あける,開ける|Open;とる,取る|Take;たたかう,戦う,こうげき,攻撃|Attack;ぼうぎょ,防御|Defend;にげる,逃げる|Run;わざ,技|Moves;ひっさつ,必殺技|Special Move;かいふく,回復|Heal;オート|Auto;ぶき,武器|Weapon;よろい,鎧|Armor;たて,盾|Shield;かぶと,兜|Helmet;くつ,靴|Boots;アクセサリー,アクセサリ|Accessory;ぼうぐ,防具|Armor;くすり,薬|Medicine;やくそう,薬草|Medicinal Herb;きずぐすり|Potion;どくけし,毒消し|Antidote;かぎ,鍵|Key;レベル|Level;けいけんち,経験値|EXP;たいりょく,体力|HP;まりょく,魔力|Magic Power;ちから,力|Strength;みのまもり|Resilience;すばやさ,素早さ|Speed;こうげき力,攻撃力|Attack Power;ぼうぎょ力,守備力,防御力|Defense;かしこさ,賢さ|Wisdom;うんのよさ,運|Luck;めいちゅう,命中|Accuracy;どく,毒|Poison;まひ,麻痺|Paralysis;ねむり,眠り|Sleep;こんらん,混乱|Confusion;かう,買う,購入|Buy;うる,売る,売却|Sell;みせ,店,ショップ|Shop;ぶきや,武器屋|Weapon Shop;どうぐや,道具屋|Item Shop;やどや,宿屋|Inn;しょじきん,所持金|Money;ゴールド|Gold;うりきれ,売り切れ|Sold Out;ゲームオーバー|Game Over;ステージ|Stage;ひとりで,一人で|Single Player;みんなで|Multiplayer;たいせん,対戦|Versus;つうしん,通信|Connect;なまえ,名前|Name;おとこのこ,男の子|Boy;おんなのこ,女の子|Girl;ゆうしゃ,勇者|Hero;せんし,戦士|Warrior;そうりょ,僧侶|Prie"
            + "st;まほうつかい,魔法使い|Mage;ポーズ|Pause;リトライ|Retry;新しい,NEW|New;入手,ゲット|Obtained;合計|Total;スコア|Score";
    private static final String KANA = "ゆうしゃ 勇者,おうさま 王様,おうじょ 王女,ひめさま 姫様,まおう 魔王,まもの 魔物,まほう 魔法,まち 町,くに 国,むら 村,しろ 城,へいわ 平和,せかい 世界,でんせつ 伝説,とりもどす 取り戻す,とりもどし 取り戻し,たおして 倒して,たおした 倒した,たおす 倒す,たおせ 倒せ,たたかい 戦い,たたかう 戦う,ぼうけん 冒険,たびびと 旅人,どうぐ 道具,そうび 装備,ぶき 武器,つるぎ 剣,やくそう 薬草,きずぐすり 傷薬,たからばこ 宝箱,かぎ 鍵,どうくつ 洞窟,とびら 扉,つかった 使った,つかう 使う,つかって 使って,てにいれた 手に入れた,みつけた 見つけた,しらべた 調べた,なかま 仲間,ともだち 友達,きみ 君,わたし 私,ぼく 僕,おれ 俺,じぶん 自分,みんな 皆,ちから 力,こころ 心,なまえ 名前,いのち 命,みち 道,もり 森,やま 山,うみ 海,かわ 川,はなし 話,きた 北,みなみ 南,ひがし 東,にし 西,あぶない 危ない,きをつけ 気をつけ,おしえて 教えて,たすけて 助けて,ありがとう ありがとう,やどや 宿屋,おかね お金,けいけんち 経験値,あらわれた 現れた,こうげき 攻撃,にげだした 逃げ出した,ねむって 眠って,はやく 早く,ひと 人,ところ 所,むかし 昔,つよい 強い,よわい 弱い,きかい 機械,かいはつ 開発,こうじ 工事,やめた 止めた,でんき 電気,けんきゅう 研究,はかせ 博士,しぜん 自然,こども 子供,おとな 大人,せんせい 先生,しょうぶ 勝負,たいせつ 大切,ほんとう 本当,さいきん 最近,いっしょ 一緒,ばしょ 場所,かいだん 階段,へや 部屋,みせ 店";
    private static final Map<String, String> GLOSSARY = new HashMap<>(), KANJI = new HashMap<>();
    private static final List<String> KNOWN = new ArrayList<>();
    private static final Pattern PARTS = Pattern.compile("^([▶►▷・●◆■>]*)(.*?)([？?！!。…]*)$");
    private static final Pattern SPEAKER = Pattern.compile("^([^「」]{1,8})「(.+?)」?$");
    private static final Pattern BARE = Pattern.compile(
            "^(の|を|は|も|へ|と|や|に|から|まで|より|です|だ|な(?![いかくっるり])|で(?![るたてき])|が(?![るっりれらろ])|か(?!な[いかくけ]|[せれっん])).*", Pattern.DOTALL);
    private static final Pattern STOP = Pattern.compile(
            "^(を|から|けど|の|が(?![るっりれ])|は|も|へ|に|と|んだ|よ(?!う)|ね|わ|ぞ|ぜ|か(?![らっれせなん])|な(?![いかくけっ])).*", Pattern.DOTALL);

    static {
        for (String e : LABELS.split(";")) {
            int p = e.indexOf('|');
            for (String w : e.substring(0, p).split(",")) GLOSSARY.put(w.trim(), e.substring(p + 1));
        }
        for (String e : KANA.split(",")) { String[] p = e.split(" "); KANJI.put(p[0], p[1]); }
        for (String w : GLOSSARY.keySet()) if (w.length() > 1 && w.matches("[ぁ-んー]+")) KNOWN.add(w);
        for (String w : KANJI.keySet()) if (!KNOWN.contains(w)) KNOWN.add(w);
        Collections.sort(KNOWN, (a, b) -> b.length() - a.length());
    }

    static String lookup(String t) {
        Matcher m = PARTS.matcher(t.replaceAll("[\\s\u3000]+", ""));
        if (!m.matches()) return null;
        String v = GLOSSARY.get(m.group(2)), e = m.group(3);
        return v == null ? null : v + (e.matches(".*[？?].*") ? "?" : e.matches(".*[！!].*") ? "!" : "");
    }

    private static char at(String t, int i) { return i >= 0 && i < t.length() ? t.charAt(i) : 0; }
    private static boolean kanji(char c) { return Blocks.kanji(c) || c == '〆' || c == 'ヶ'; }
    private static boolean hira(char c) { return c >= 'ぁ' && c <= 'ん'; }

    /** Where an inflected word ends, given the text after its last kanji: れちゃったの？ gives れちゃった. */
    private static int ending(String t, int i) {
        int n = i;
        while (hira(at(t, n))) n++;
        String run = t.substring(i, n);
        if (run.isEmpty() || BARE.matcher(run).matches()) return i;
        // A one-letter link between two kanji, as in 引き継ぐ, is still the same word.
        if (run.length() == 1 && kanji(at(t, n)) && "きりちしみびえけせれめべ".contains(run)) {
            while (kanji(at(t, n))) n++;
            return ending(t, n);
        }
        for (int k = 1; k < run.length(); k++) {
            String r = run.substring(k);
            if (STOP.matcher(r).matches()) return i + k;
            if (r.charAt(0) == 'で' && "すしき".indexOf(at(r, 1)) < 0 && "んい".indexOf(run.charAt(k - 1)) < 0) return i + k;
        }
        return n;
    }

    /** The word around character i, using dictionary cuts where the rules have nothing to say. */
    static int[] at(String t, int[] cuts, int i) {
        if (hira(at(t, i))) for (String w : KNOWN) {
            int p = t.lastIndexOf(w, i);
            if (p >= 0 && p + w.length() > i && !kanji(at(t, p - 1))) return new int[]{p, p + w.length()};
        }
        int k = i;
        while (hira(at(t, k))) k--;
        if (kanji(at(t, k))) {
            int z = ending(t, k + 1);
            if (i < z) {
                int c = 0;
                while (c < cuts.length - 2 && cuts[c + 1] <= k) c++;
                int a = cuts[c], e = Math.max(cuts[c + 1], a + 1);
                while (e > a && hira(at(t, e - 1))) e--;
                if (a > 1 && hira(at(t, a - 1)) && kanji(at(t, a - 2)) && ending(t, a - 1) >= z)
                    while (a > 0 && (kanji(at(t, a - 1)) || hira(at(t, a - 1)) && kanji(at(t, a - 2)))) a--;
                return new int[]{a, Math.max(e, kanji(at(t, e)) ? e : ending(t, e))};
            }
            // A particle right after a noun stands alone, whatever the dictionary makes of it.
            if (i == k + 1 && z == i && "がをはにへもの".indexOf(t.charAt(i)) >= 0) return new int[]{i, i + 1};
        }
        int c = 0;
        while (c < cuts.length - 2 && cuts[c + 1] <= i) c++;
        int a = c, z = c;
        if (loose(t, cuts, c)) {
            while (loose(t, cuts, a - 1)) a--;
            while (loose(t, cuts, z + 1)) z++;
        }
        return new int[]{cuts[a], cuts[z + 1]};
    }

    private static boolean loose(String t, int[] cuts, int n) {
        return n >= 0 && n < cuts.length - 1 && cuts[n + 1] - cuts[n] == 1 && hira(at(t, cuts[n])) && "をはがのにでとも".indexOf(at(t, cuts[n])) < 0;
    }

    /** Splits a whole sentence into words and punctuation, with no gaps or overlaps. */
    static int[][] split(String t, int[] cuts) {
        List<int[]> out = new ArrayList<>();
        for (int i = 0; i < t.length(); ) {
            int end = i + 1;
            if (letter(t.charAt(i))) {
                end = Math.max(end, at(t, cuts, i)[1]);
                // Stop where a later character already belongs to its own, different word.
                for (int k = i + 1; k < end; k++) if (!letter(t.charAt(k))) { end = k; break; }
            } else while (end < t.length() && !letter(t.charAt(end)) && t.charAt(end) != '\n' && t.charAt(end - 1) != '\n') end++;
            out.add(new int[]{i, end});
            i = end;
        }
        return out.toArray(new int[0][]);
    }

    static boolean letter(char c) { return Character.isLetterOrDigit(c) || c == 'ー' || c == '々'; }

    // ---- offline translator ----

    /** Older and children's games write in kana only. The offline model reads kanji far better, so common words are swapped first. */
    private static String kanji(String t) {
        for (int i = 0; i < t.length(); i++) if (Blocks.kanji(t.charAt(i))) return t.replaceAll("[\\s\u3000]+", "");
        StringBuilder sb = new StringBuilder();
        for (String w : t.split("[\\s\u3000]+")) {
            String hit = "";
            for (String k : KANJI.keySet()) if (k.length() > hit.length() && w.startsWith(k)) hit = k;
            sb.append(hit.isEmpty() ? w : KANJI.get(hit) + w.substring(hit.length()));
        }
        return sb.toString();
    }

    /** Lines for the offline model. from[i] = {text index, 1 when the line is a speaker's name}. */
    static List<String> lines(List<String> texts, List<int[]> from) {
        List<String> out = new ArrayList<>();
        for (int i = 0; i < texts.size(); i++) for (String l : texts.get(i).split("\n")) {
            Matcher m = SPEAKER.matcher(l);
            if (m.matches()) {
                out.add(kanji(m.group(1)));
                from.add(new int[]{i, 1});
                l = m.group(2);
            } else l = l.replaceAll("^[「『]|[」』]$", "");
            out.add(kanji(l));
            from.add(new int[]{i, 0});
        }
        return out;
    }

    static List<String> join(List<String> lines, List<String> english, List<int[]> from, int n) {
        StringBuilder[] sb = new StringBuilder[n];
        for (int i = 0; i < n; i++) sb[i] = new StringBuilder();
        for (int i = 0; i < lines.size(); i++) {
            String g = lookup(lines.get(i)), s = g != null ? g : clean(english.get(i));
            StringBuilder b = sb[from.get(i)[0]];
            b.append(from.get(i)[1] == 1 ? s.replaceAll("[.,]$", "") + ": " : s + "\n");
        }
        List<String> out = new ArrayList<>();
        for (StringBuilder b : sb) out.add(b.toString().trim());
        return out;
    }

    static String clean(String s) {
        s = s.trim().replaceAll("(?i)\\b(\\w+)([,.] \\1\\b){2,}", "$1");
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    /** Tidies the translation of a fragment: no full stop unless the Japanese ends one. */
    static String fragment(String jp, String en) {
        if (!jp.matches("(?s).*[。！？!?.]$") && en.matches("(?s).*[^.]\\.$")) en = en.substring(0, en.length() - 1);
        for (int i = 0; i < en.length(); i++) if (en.charAt(i) < 0x250 && Character.isLetterOrDigit(en.charAt(i))) return en;
        return "No match for just that. Drag over a little more.";
    }
}
