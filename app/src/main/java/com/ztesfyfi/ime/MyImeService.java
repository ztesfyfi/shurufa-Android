package com.ztesfyfi.ime;

import android.Manifest;
import android.app.AlertDialog;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.inputmethodservice.InputMethodService;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.text.InputType;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.view.Gravity;
import android.view.Window;
import android.view.WindowManager;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** 自研输入法主体：默认笔画输入，可切拼音 / 英文 / 符号 / 表情 / 语音。 */
public class MyImeService extends InputMethodService {

    private static final String PREF = "myime";
    private static final String KEY_MODE = "default_mode";
    private static final String KEY_SKIN = "skin";
    private static final String KEY_SKIN_ID = "skin_id";
    private static final String KEY_HEIGHT = "key_height";
    private static final String KEY_PHRASES = "phrases";
    private static final String CLIP_KEY = "clip_history";
    private static final String FREQ_KEY = "user_freq";
    private static final String FREQ_TIME_KEY = "user_freq_time";
    private static final String LEARN_KEY = "phrase_counts";
    private static final int CLIP_LIMIT = 200;
    /** 顶部只有一行：平时是工具栏，打字时被候选栏覆盖，面板页显示标题。 */
    private static final int HEADER_HEIGHT = 42;
    /** 键盘框外面那一行：专门浮着显示笔画/拼音编码，高度固定，避免打字时键位跳动。 */
    private static final int CODE_STRIP_HEIGHT = 26;
    /** 同一句话连续打满 3 次，自动收进常用语。 */
    private static final int LEARN_MIN_COUNT = 3;
    private static final int PHRASE_LIMIT = 200;
    private static final String KEY_RECENT_SYMBOLS = "recent_symbols";
    private static final int RECENT_SYMBOL_LIMIT = 30;

    /** 键盘当前显示的页。 */
    private static final int PAGE_KEY = 0;
    private static final int PAGE_SYMBOL = 1;
    private static final int PAGE_CLIP = 2;
    private static final int PAGE_PANEL = 3;
    private static final int PAGE_IME = 4;
    private static final int PAGE_EMOJI = 5;
    private static final int PAGE_PHRASE = 6;
    private static final int PAGE_SKIN = 7;
    private static final int PAGE_LAYOUT = 8;
    private static final int PAGE_VOICE = 9;
    private static final int PAGE_ABOUT = 10;
    private static final int PAGE_NUM = 11;
    private static final int PAGE_MORE = 12;

    /**
     * 词库。进程刚起时是一个空壳（任何查询都返回空），
     * 真正的词条由后台线程解析完再整体换上，主线程一秒都不等。
     */
    private volatile Dictionary dict;
    /** 词库是否已经装好。没装好时不做「新词收录」，否则整词也会被当成新词收进来。 */
    private volatile boolean dictReady = false;
    /** 后台解析失败（一般是内存不够）。下次弹键盘会再试一次。 */
    private volatile boolean dictFailed = false;

    private SharedPreferences prefs;
    private String mode;
    private boolean english = false;
    /** 英文键盘当前是否大写（「大写」键切换，状态保持到再点一次）。 */
    private boolean enUpper = false;
    private int page = PAGE_KEY;
    private int symbolTab = 0;
    private int symbolTabScrollX = 0;
    private int emojiTab = 0;
    private int emojiTabScrollX = 0;
    /** 最近点过的符号，常用分类里排最前。 */
    private final java.util.List<String> recentSymbols = new java.util.ArrayList<>();
    private boolean associating = false;
    /** 候选栏最右侧固定操作键：普通候选为展开，联想状态为关闭。 */
    private TextView candidateActionBtn;
    private String assocBase = "";
    /** 联想链累计起来的整句，如「你」+「死我活」，用来对齐词库里的整词。 */
    private String assocChain = "";
    private int assocSteps = 0;
    /** 联想最多连点多少次（不输入编码，一直点联想词）。 */
    private static final int ASSOC_MAX = 10;
    private ClipboardManager clipboard;
    private final List<String> clipHistory = new ArrayList<>();
    private final java.util.HashMap<String, Integer> userFreq = new java.util.HashMap<>();
    /** 词 → 最后一次上屏时间（毫秒）。排序时按它做衰减，老词自动让位。 */
    private final java.util.HashMap<String, Long> freqTime = new java.util.HashMap<>();
    /** 词频最多记到这么多次，再多也没区分意义。 */
    private static final int FREQ_MAX = 99;
    /** 词频有改动还没落盘（每按一个字都写一次 JSON 太亏，攒一下再写）。 */
    private boolean freqDirty = false;
    private boolean freqSavePending = false;
    private final android.os.Handler uiHandler =
            new android.os.Handler(android.os.Looper.getMainLooper());
    /** 自动学习：连续上屏内容的出现次数。 */
    private final java.util.HashMap<String, Integer> phraseCounts = new java.util.HashMap<>();

    // ---------------- 组词学习（拼音逐字上屏 → 造词） ----------------
    /** 最近连续上屏的单字（最多 5 个）。 */
    private final StringBuilder wordLearnChars = new StringBuilder();
    /** 与上面一一对应的音节，用空格分开，如 you hua shi。 */
    private final StringBuilder wordLearnCode = new StringBuilder();
    private long wordLearnAt = 0;
    /**
     * 两次单字上屏间隔超过这么久就不算同一次组词。
     * 给得宽一点：选完一个字再去打下一个拼音，正常情况下 10 秒内打不完。
     * 真正的断句靠空格/标点/回删/整词上屏来判定。
     */
    private static final long WORD_LEARN_GAP = 90000;
    private static final String USER_WORDS_KEY = "user_words";
    /** 自造词上限，超了先丢最早收的。 */
    private static final int USER_WORDS_MAX = 1500;
    /** 用户自造词：词 → 带音节空格的拼音。 */
    private final java.util.LinkedHashMap<String, String> userWords = new java.util.LinkedHashMap<>();
    private long learnToastAt = 0;
    private final StringBuilder composing = new StringBuilder();

    private int keyHeight = 56;
    /** 电视模式：没有触摸屏，全靠遥控器方向键，键位要更大、可聚焦、有焦点框。 */
    private boolean tv;
    /** 电视上按键高度放大 25%，坐着两米外也看得清。 */
    private int heightBoost = 100;
    /** 方向键导航用的行列表，每一行是从左到右可聚焦的格子。 */
    private final List<List<View>> navRows = new ArrayList<>();
    /** navRows 里第几行开始是键盘本体（前面是工具栏/候选栏/标题栏）。 */
    private int navKeyStart = 0;
    /** 上一次焦点落在哪个键上（按文字记），重绘键盘后能回到原处。 */
    private String lastFocusLabel;
    private boolean navBusy = false;
    /** 被输入法吞掉的硬件按键，抬起时一并吞掉，避免应用再收到一次。 */
    private int hwKey = 0;
    /** 电视上只提示一次「去开无障碍」，不然每次弹键盘都弹个 Toast 很烦。 */
    /** 当前皮肤 id；皮肤清单来自 assets/skins + filesDir/skins（导入的搜狗皮肤）。 */
    private String skinId = "";
    private List<Skin> skins = new ArrayList<>();
    private int cKbBg, cKeyBg, cGrayBg, cStroke, cText, cAccent;

    private LinearLayout rootView;
    private FrameLayout codeStrip;
    private LinearLayout panel;
    private FrameLayout headerBox;
    private LinearLayout toolbarBar;
    private LinearLayout candidateBarWrap;
    private HorizontalScrollView candidateBarView;
    private LinearLayout keyboardArea;
    private LinearLayout candidateRow;
    private TextView composingView;
    private LinearLayout titleBar;
    private TextView titleView;

    // ---------------- 语音 ----------------
    private SpeechRecognizer sr;
    private boolean listening = false;
    private String voiceStatus = "";
    private String voicePartial = "";
    private TextView voiceStatusView;

    /** 九键当前选中的拼音组合（如 de）；空表示用默认（最可能的那个）。 */
    private String t9Combo = "";
    /** 用户在拼音候选栏「精确」菜单中明确选择的音节切分，如 ji'an。 */
    private String selectedPinyinSplit = "";
    private TextView pinyinExactBtn;
    private int t9ComboIdx = -1;

    /** 首行工具栏 + 设置面板的图标。 */
    private static final String[][] PANEL_ITEMS = {
            {"⚙️", "设置"}, {"💬", "常用语"}, {"📋", "剪贴板"}, {"🎤", "语音输入"}, {"🎨", "皮肤"},
            {"🧩", "主题布局"}, {"✳️", "符号"}, {"😊", "表情"}, {"⌨️", "输入方式"}, {"🔄", "同步数据"},
            {"ℹ️", "关于"}};

    /** 输入方式面板。 */
    private static final String[][] INPUT_MODES = {
            {"五", "五笔输入", "wubi"},
            {"一", "笔画输入", "stroke"},
            {"拼", "拼音26键", "pinyin"},
            {"双", "双拼输入", "shuangpin"},
            {"9", "拼音9键", "pinyin9"},
            {"英", "英文输入", "english"},
            {"✳️", "符号", "symbol"},
            {"😊", "表情", "emoji"},
            {"🎤", "语音输入", "voice"},
            {"📋", "剪贴板", "clip"},
            {"💬", "常用语", "phrase"}};

    private static final String[] HEIGHT_NAMES = {"紧凑", "标准", "宽大"};
    private static final int[] HEIGHT_VALUES = {48, 56, 64};

    /** 搜狗符号面板的 20 个分类，另起一页显示。 */
    private static final String[] SYMBOL_TABS = {
            "常用", "中文", "英文", "网络", "数学", "角标", "序号", "音标", "拼音", "平假",
            "片假", "箭头", "特殊", "注音", "部首", "俄文", "希腊", "制表", "土音", "藏文"};

    private static final String[] SYMBOLS = {
            "， 。 ？ ！ 、 ； ： “ ” ‘ ’ （ ） 《 》 【 】 … — ～ · ￥ @ % # & * + - = /",
            "， 。 、 ； ： ？ ！ “ ” ‘ ’ （ ） 《 》 【 】 〔 〕 〖 〗 「 」 『 』 〈 〉 ﹏ … — ～ · 〃 々 〆 〇",
            ", . ? ! ; : ( ) [ ] { } < > / - _ + = & * # % @ ~ | $ ^",
            "@ # ￥ % & * ~ ° ℃ ℉ € £ ¤ § ¶ † ‡ ※ ◎ ○ ● △ ▲ ▽ ▼ □ ■ ☆ ★ ♡ ♥ ✓ ✗ © ® ™",
            // 数学：先放原来「数字」分类的全部内容（带圈/括号数字、分数一个不少），
            // 再按「运算符 → 关系 → 集合 → 微积分 → 几何 → 希腊字母」补常规数学字符
            "0 1 2 3 4 5 6 7 8 9 ⓪ ① ② ③ ④ ⑤ ⑥ ⑦ ⑧ ⑨ ⑩ ⑴ ⑵ ⑶ ⑷ ⑸ ⑹ ⑺ ⑻ ⑼ ⑽ "
                    + "⅓ ½ ¼ ¾ ⅔ ⅛ ⅜ ⅝ ⅞ "
                    + "+ − × ÷ ± ∓ = ≠ ≈ ≡ ≢ ∼ ≅ < > ≤ ≥ ≪ ≫ "
                    + "∞ ∝ % ‰ ∴ ∵ √ ∛ ∜ ² ³ ⁿ "
                    + "∑ ∏ ∫ ∬ ∮ ∂ ∆ ∇ ∈ ∉ ∋ ∌ ⊂ ⊃ ⊆ ⊇ ∪ ∩ ∅ ∧ ∨ ¬ ∀ ∃ ∄ "
                    + "∠ ⊥ ∥ ° ′ ″ ⌈ ⌉ ⌊ ⌋ ⟨ ⟩ "
                    + "π Π Δ Ω μ σ α β γ θ λ φ ω",
            "⁰ ¹ ² ³ ⁴ ⁵ ⁶ ⁷ ⁸ ⁹ ₀ ₁ ₂ ₃ ₄ ₅ ₆ ₇ ₈ ₉ ⁺ ⁻ ⁼ ⁽ ⁾ ⁿ ™ ℠ ® ©",
            "① ② ③ ④ ⑤ ⑥ ⑦ ⑧ ⑨ ⑩ ⒈ ⒉ ⒊ ⒋ ⒌ ⒍ ⒎ ⒏ ⒐ ⒑ Ⅰ Ⅱ Ⅲ Ⅳ Ⅴ Ⅵ Ⅶ Ⅷ Ⅸ Ⅹ ㈠ ㈡ ㈢ ㈣ ㈤",
            "ɑ ɒ ɔ ə ɛ ɪ ʊ ʌ æ θ ð ʃ ʒ ŋ ʧ ʤ ˈ ˌ ː ˑ ʰ ʲ ʷ ʼ ʔ ʕ ʙ ʦ ʣ",
            "ā á ǎ à ē é ě è ī í ǐ ì ō ó ǒ ò ū ú ǔ ù ǖ ǘ ǚ ǜ ü ê ń ň ǹ ɑ ɡ",
            "あ い う え お か き く け こ さ し す せ そ た ち つ て と な に ぬ ね の は ひ ふ へ ほ ま み む め も や ゆ よ ら り る れ ろ わ を ん が ぎ ぐ げ ご",
            "ア イ ウ エ オ カ キ ク ケ コ サ シ ス セ ソ タ チ ツ テ ト ナ ニ ヌ ネ ノ ハ ヒ フ ヘ ホ マ ミ ム メ モ ヤ ユ ヨ ラ リ ル レ ロ ワ ヲ ン ガ ギ グ ゲ ゴ ァ ィ ゥ ェ ォ",
            "← ↑ → ↓ ↔ ↕ ⇄ ⇅ ⇆ ⇇ ⇈ ⇉ ⇊ ⇋ ⇌ ⇒ ⇔ ⇚ ⇛ ➔ ➘ ➙ ➚ ➛ ➜ ➝ ➞ ➟ ➠ ➡ ➢ ➣ ➤ ➥ ➦ ➧ ➨ ↚ ↛ ↜ ↝ ↞ ↟",
            "§ ¶ † ‡ • ‣ ⁃ ‧ ※ ⁂ ⁄ ‼ ⁇ ⁈ ⁉ ‽ ◇ ◆ ○ ● ◎ ◉ △ ▲ ▽ ▼ □ ■ ☆ ★ ♠ ♣ ♥ ♦ ♩ ♪ ♫ ♬ ✓ ✗ ✘ ✙ ✚ ✛ ✜ ✝ ✞ ✟ ⚑ ⚐ ⚒ ⚓ ⚔ ⚕ ⚖ ⚗ ⚘ ⚙",
            "ㄅ ㄆ ㄇ ㄈ ㄉ ㄊ ㄋ ㄌ ㄍ ㄎ ㄏ ㄐ ㄑ ㄒ ㄓ ㄔ ㄕ ㄖ ㄗ ㄘ ㄙ ㄚ ㄛ ㄜ ㄝ ㄞ ㄟ ㄠ ㄡ ㄢ ㄣ ㄤ ㄥ ㄦ ㄧ ㄨ ㄩ ˊ ˇ ˋ ˙",
            "一 丨 丶 丿 乙 亅 二 亠 人 儿 入 八 冂 冖 冫 几 凵 刀 力 勹 匕 匚 匸 十 卜 卩 厂 厶 又 口 囗 土 士 夂 夊 夕 大 女 子 宀 寸 小 尢 尸 屮 山 巛 工 己 巾 干",
            "А Б В Г Д Е Ё Ж З И Й К Л М Н О П Р С Т У Ф Х Ц Ч Ш Щ Ъ Ы Ь Э Ю Я а б в г д е ё ж з и й к л м н о п р с т у ф х ц ч ш щ ъ ы ь э ю я",
            "Α Β Γ Δ Ε Ζ Η Θ Ι Κ Λ Μ Ν Ξ Ο Π Ρ Σ Τ Υ Φ Χ Ψ Ω α β γ δ ε ζ η θ ι κ λ μ ν ξ ο π ρ σ τ υ φ χ ψ ω",
            "─ │ ┌ ┐ └ ┘ ├ ┤ ┬ ┴ ┼ ═ ║ ╔ ╗ ╚ ╝ ╠ ╣ ╦ ╩ ╬ ╭ ╮ ╰ ╯ ╱ ╲ ╳ ╴ ╵ ╶ ╷ ╸ ╹ ╺ ╻ ╼ ╽ ╾ ╿",
            "ㄪ ㄫ ㄬ ㆠ ㆡ ㆢ ㆣ ㆤ ㆥ ㆦ ㆧ ㆨ ㆩ ㆪ ㆫ ㆬ ㆭ ㆮ ㆯ ㆰ ㆱ ㆲ ㆳ ㆴ ㆵ ㆶ ㆷ ㆸ ㆹ ㆺ ㆻ ㆼ ㆽ ㆾ ㆿ",
            "ཀ ཁ ག ང ཅ ཆ ཇ ཉ ཏ ཐ ད ན པ ཕ བ མ ཙ ཚ ཛ ཝ ཞ ཟ འ ཡ ར ལ ཤ ས ཧ ཨ ་ ། ༎ ༄ ༅ ༆ ༇ ༈ ༉ ༊"};

    /** 表情分类与内容：从 assets/emoji.tsv 读，见 gen_emoji.py。 */
    private String[] emojiTabs = {"表情"};
    private String[] emojis = {""};

    /** assets/emoji.tsv 每行「分类<TAB>表情 表情 ...」。 */
    private void loadEmojiAssets() {
        java.util.List<String> tabs = new java.util.ArrayList<>();
        java.util.List<String> data = new java.util.ArrayList<>();
        try (java.io.BufferedReader r = new java.io.BufferedReader(
                new java.io.InputStreamReader(getAssets().open("emoji.tsv"), "UTF-8"))) {
            String line;
            while ((line = r.readLine()) != null) {
                String[] p = line.split("\t", 2);
                if (p.length < 2 || p[0].isEmpty()) continue;
                tabs.add(p[0]);
                data.add(p[1]);
            }
        } catch (java.io.IOException e) {
            e.printStackTrace();
        }
        if (!tabs.isEmpty()) {
            emojiTabs = tabs.toArray(new String[0]);
            emojis = data.toArray(new String[0]);
            if (emojiTab >= emojiTabs.length) emojiTab = 0;
        }
    }

    /**
     * 电视（Android TV / 盒子）单独调一套尺寸：UI 模式是 TELEVISION，或者有 Leanback
     * 又没有触摸屏。字体整体放大一档，键高再涨 25%，离着两米也看得清。
     */
    private static boolean detectTv(Context c) {
        try {
            Configuration cfg = c.getResources().getConfiguration();
            if ((cfg.uiMode & Configuration.UI_MODE_TYPE_MASK)
                    == Configuration.UI_MODE_TYPE_TELEVISION) {
                return true;
            }
            PackageManager pm = c.getPackageManager();
            return pm.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
                    && !pm.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN);
        } catch (Throwable t) {
            return false;
        }
    }

    @Override
    protected void attachBaseContext(Context base) {
        // 电视包强制走电视尺寸；手机包只在真的检测到电视时才自适应
        tv = detectTv(base);
        if (!tv) {
            super.attachBaseContext(base);
            return;
        }
        // 电视上键盘大约占下面一半屏幕（1080 屏约 550px），再高就顶掉应用内容了
        heightBoost = 96;
        Configuration cfg = new Configuration(base.getResources().getConfiguration());
        cfg.fontScale = Math.max(cfg.fontScale, 1.25f);
        super.attachBaseContext(base.createConfigurationContext(cfg));
    }

    @Override
    public void onCreate() {
        super.onCreate();
        prefs = getSharedPreferences(PREF, MODE_PRIVATE);
        // 先把空壳放上：6.3MB / 22.5 万行的解析绝不能占着主线程
        dict = Dictionary.empty(this);
        mode = prefs.getString(KEY_MODE, "stroke");
        // v1.3 起整体压矮键盘（约占屏幕三分之一），老版本存的高度做一次迁移
        if (!prefs.getBoolean("height_v13", false)) {
            prefs.edit().putInt(KEY_HEIGHT, 56).putBoolean("height_v13", true).apply();
        }
        keyHeight = prefs.getInt(KEY_HEIGHT, 56) * heightBoost / 100;
        loadUserFreq();
        loadUserWords();
        loadEmojiAssets();
        loadSkins();
        loadPhraseCounts();
        loadRecentSymbols();
        loadClipHistory();
        clipboard = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (clipboard != null) {
            clipboard.addPrimaryClipChangedListener(() -> captureClip());
        }
        // 后台定时同步：按设置挂上/取消周期任务。幂等，放子线程避免拖慢第一次弹键盘
        new Thread(() -> {
            try {
                SyncScheduler.apply(this);
            } catch (Throwable ignored) {
            }
        }, "myime-schedule").start();
        startDictLoad();
    }

    /**
     * 后台线程解析词库，解析完整体换上。
     *
     * 以前是 onCreate 里同步 load()，冷启动时主线程要读完 6.3MB、建 22.5 万个词条对象
     * （桌面 JVM 约 200ms，手机上 0.6–1.5s，还要加上资产解压），键盘白屏或卡住的
     * 就是这段时间。现在键盘先出来，词库到了再补候选。
     */
    private void startDictLoad() {
        final String warmMode = mode;
        new Thread(() -> {
            Dictionary loaded;
            try {
                loaded = Dictionary.load(getApplicationContext());
            } catch (Throwable t) {
                // 词库解析失败也要能打字：保持空词库（还能输英文、数字、符号），
                // 但要让用户看得出来是失败了，而不是以为键盘坏了
                dictFailed = true;
                uiHandler.post(() -> {
                    if (candidateRow != null) updateCandidates();
                });
                return;
            }
            if (loaded.size() == 0) return;
            // 当前输入方式的索引（笔画/五笔/九键）顺手建好，别留到第一次击键才卡
            try {
                loaded.warm(warmMode);
            } catch (Throwable ignored) {
            }
            uiHandler.post(() -> onDictLoaded(loaded));
        }, "myime-dict").start();
    }

    /** 词库到手：换上去，把自造词补进来，再把正在打的编码重算一遍候选。 */
    private void onDictLoaded(Dictionary loaded) {
        dict = loaded;
        try {
            // 空壳期间学的词只进了 prefs，这里重新灌进正式词库
            loadUserWords();
        } catch (Throwable ignored) {
        }
        dictReady = true;
        try {
            // 键盘视图可能还没建好（服务先起、键盘后弹），这时候没有候选栏可刷
            if (candidateRow == null) return;
            if (composing.length() > 0) {
                updateCandidates();
            } else if (associating && !assocChain.isEmpty()) {
                showAssociation(assocChain);
            }
        } catch (Throwable ignored) {
        }
    }

    @Override
    public View onCreateInputView() {
        // 输入法窗口本身也要透明：不然上方那 26dp 编码行在没输入时会露出主题的白底
        try {
            Window win = getWindow() == null ? null : getWindow().getWindow();
            if (win != null) win.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        } catch (Throwable ignored) {
        }
        try {
            return buildInputView();
        } catch (Throwable t) {
            TextView err = new TextView(this);
            err.setText("键盘初始化失败，请把这行字发给我：\n" + t);
            err.setTextColor(Color.RED);
            err.setPadding(dp(16), dp(16), dp(16), dp(16));
            return err;
        }
    }

    private View buildInputView() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.TRANSPARENT);
        rootView = root;

        // ---- 编码胶囊：飘在键盘框之外的上方一行，专门显示 横/竖/折 这类笔画记录 ----
        codeStrip = new FrameLayout(this);
        codeStrip.setBackgroundColor(Color.TRANSPARENT);
        codeStrip.setClipChildren(false);
        composingView = new TextView(this);
        composingView.setTextSize(15);
        composingView.setTextColor(Color.WHITE);
        composingView.setGravity(Gravity.CENTER);
        composingView.setSingleLine(true);
        composingView.setPadding(dp(16), 0, dp(16), 0);
        applyingChipBg();
        composingView.setElevation(dp(6));
        FrameLayout.LayoutParams chipLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, dp(24 * heightBoost / 100));
        chipLp.gravity = Gravity.START | Gravity.CENTER_VERTICAL;
        chipLp.leftMargin = dp(8);
        codeStrip.addView(composingView, chipLp);
        composingView.setVisibility(View.GONE);
        // 九键：点胶囊切换拼音组合（de → fen → …）
        composingView.setOnClickListener(v -> {
            if ("pinyin9".equals(mode) && composing.length() > 0) cycleT9Combo();
        });
        root.addView(codeStrip, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(CODE_STRIP_HEIGHT * heightBoost / 100)));

        // ---- 键盘框（自己的底色，和上面的编码胶囊分成两层） ----
        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        applyPanelBg();
        root.addView(panel, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        // 顶部只占一行：工具栏 / 候选栏 / 面板标题，三者叠放互相覆盖
        headerBox = new FrameLayout(this);
        panel.addView(headerBox, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(HEADER_HEIGHT * heightBoost / 100)));

        // ① 首行工具栏：设置(APP图标) / 表情 / 输入方式 / 语音 / 收起
        toolbarBar = new LinearLayout(this);
        toolbarBar.setOrientation(LinearLayout.HORIZONTAL);
        toolbarBar.setBackgroundColor(cKeyBg);
        toolbarBar.setPadding(dp(4), dp(1), dp(4), dp(1));
        toolbarBar.addView(toolItem(appIconView(), "设置", v -> openPanel()));
        toolbarBar.addView(toolItem(iconText("😊"), "表情", v -> openEmoji()));
        toolbarBar.addView(toolItem(iconText("⌨️"), "输入方式", v -> openImePanel()));
        toolbarBar.addView(toolItem(iconText("🎤"), "语音", v -> startVoice()));
        toolbarBar.addView(toolItem(iconText("▾"), "收起", v -> requestHideSelf(0)));
        headerBox.addView(toolbarBar, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        // ② 候选栏：只有候选词 + 右侧「更多」，编码已经移到上面那行胶囊
        candidateBarWrap = new LinearLayout(this);
        candidateBarWrap.setOrientation(LinearLayout.HORIZONTAL);
        candidateBarWrap.setGravity(Gravity.CENTER_VERTICAL);
        // 浮起来的一行：不铺底色，候选词直接透出下层，像负一屏那样轻轻压在键盘上沿
        candidateBarWrap.setBackgroundColor(Color.TRANSPARENT);
        candidateBarWrap.setPadding(dp(6), 0, 0, 0);

        // 拼音候选栏左侧的「精确」入口：由用户选择音节边界，不自动猜唯一切分。
        pinyinExactBtn = new TextView(this);
        pinyinExactBtn.setText("精确");
        pinyinExactBtn.setTextSize(13);
        pinyinExactBtn.setTextColor(cAccent);
        pinyinExactBtn.setGravity(Gravity.CENTER);
        pinyinExactBtn.setPadding(dp(8), 0, dp(8), 0);
        pinyinExactBtn.setContentDescription("选择拼音精确切分");
        pinyinExactBtn.setVisibility(View.GONE);
        pinyinExactBtn.setOnClickListener(v -> openPinyinSplitPicker());
        candidateBarWrap.addView(pinyinExactBtn, new LinearLayout.LayoutParams(
                dp(52), LinearLayout.LayoutParams.MATCH_PARENT));

        candidateBarView = new HorizontalScrollView(this);
        candidateBarView.setHorizontalScrollBarEnabled(false);
        candidateBarView.setBackgroundColor(Color.TRANSPARENT);
        candidateRow = new LinearLayout(this);
        candidateRow.setOrientation(LinearLayout.HORIZONTAL);
        candidateRow.setGravity(Gravity.CENTER_VERTICAL);
        candidateBarView.addView(candidateRow, new HorizontalScrollView.LayoutParams(
                HorizontalScrollView.LayoutParams.WRAP_CONTENT,
                HorizontalScrollView.LayoutParams.MATCH_PARENT));
        candidateBarWrap.addView(candidateBarView, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.MATCH_PARENT, 1));

        // 倒三角：显示更多待选词（没输入时才用来收起键盘）
        candidateActionBtn = new TextView(this);
        candidateActionBtn.setText("∨");
        candidateActionBtn.setTextSize(18);
        candidateActionBtn.setMinWidth(dp(42));
        candidateActionBtn.setTextColor(cText);
        candidateActionBtn.setGravity(Gravity.CENTER);
        candidateActionBtn.setContentDescription("展开更多候选");
        candidateActionBtn.setOnClickListener(v -> {
            if (associating) {
                // 关闭当前联想，不上屏、不改动已输入文本。
                associating = false;
                assocBase = "";
                assocChain = "";
                assocSteps = 0;
                candidateActionBtn.setText("∨");
                candidateActionBtn.setContentDescription("展开更多候选");
                updateCandidates();
            } else if (page == PAGE_KEY && composing.length() > 0) {
                openMoreCandidates();
            } else {
                requestHideSelf(0);
            }
        });
        // 下拉键独立于 HorizontalScrollView，固定占据最右侧，不参与候选横向滚动。
        candidateBarWrap.addView(candidateActionBtn, new LinearLayout.LayoutParams(dp(42),
                LinearLayout.LayoutParams.MATCH_PARENT));
        // 卡片比这一行略高，盖住键盘上沿一点点，形成浮起的一行
        headerBox.setClipChildren(false);
        root.setClipChildren(false);
        FrameLayout.LayoutParams candLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, dp((HEADER_HEIGHT + 4) * heightBoost / 100));
        candLp.leftMargin = dp(6);
        candLp.rightMargin = dp(6);
        headerBox.addView(candidateBarWrap, candLp);
        candidateBarWrap.setVisibility(View.GONE);

        // ③ 面板页标题行：点一下回键盘
        titleBar = new LinearLayout(this);
        titleBar.setOrientation(LinearLayout.HORIZONTAL);
        titleBar.setGravity(Gravity.CENTER_VERTICAL);
        titleBar.setBackgroundColor(cKeyBg);
        titleBar.setOnClickListener(v -> {
            if (page == PAGE_MORE) closeMoreCandidates();
            else closeToKeyboard();
        });
        TextView titleBack = new TextView(this);
        titleBack.setText("← 键盘");
        titleBack.setTextSize(14);
        titleBack.setTextColor(cAccent);
        titleBack.setPadding(dp(10), 0, dp(10), 0);
        titleBar.addView(titleBack);
        titleView = new TextView(this);
        titleView.setTextSize(14);
        titleView.setTextColor(cText);
        titleView.setGravity(Gravity.CENTER_VERTICAL);
        titleView.setSingleLine(true);
        titleBar.addView(titleView, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.MATCH_PARENT, 1));
        headerBox.addView(titleBar, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        titleBar.setVisibility(View.GONE);

        // ---- 键盘 ----
        keyboardArea = new LinearLayout(this);
        keyboardArea.setOrientation(LinearLayout.VERTICAL);
        keyboardArea.setPadding(0, 0, 0, 0);
        panel.addView(keyboardArea, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        buildKeyboard();
        updateCandidates();
        // 电视遥控器 / 实体键盘：每个格子都要能被方向键选中，并按格子排好上下左右
        installFocusSupport(root);
        return root;
    }

    /** 键盘左右留白：手机 4dp 贴边，电视留宽一点，键不顶到屏幕边缘。 */
    private int sidePad() {
        return dp(tv ? 48 : 4);
    }

    // ---------------- 方向键（遥控器）聚焦 ----------------

    /**
     * 装上焦点支持：布局一变就重新扫一遍整棵树。
     *
     * 遥控器场景的关键是「所有能点的都能聚焦」，否则方向键会直接跳过整个键盘；
     * 其次要有可见的焦点框（setForeground 画一圈描边，不覆盖键底色），
     * 最后是上下左右要按格子走，不能让系统的几何搜索把焦点甩到别处去。
     */
    private void installFocusSupport(View root) {
        if (Build.VERSION.SDK_INT >= 26) root.setFocusableInTouchMode(true);
        root.getViewTreeObserver().addOnGlobalLayoutListener(() -> {
            if (navBusy || rootView == null) return;
            navBusy = true;
            try {
                collectRows();
                ensureFocus(false);
            } catch (Throwable ignored) {
            } finally {
                navBusy = false;
            }
        });
    }

    /** 焦点框：只在被方向键选中时描一圈，平时完全透明（不能常亮，否则满屏蓝框）。 */
    private Drawable focusRing(int color) {
        GradientDrawable on = new GradientDrawable();
        on.setColor(Color.TRANSPARENT);
        on.setCornerRadius(dp(8));
        on.setStroke(Math.max(2, dp(tv ? 4 : 2)), color);
        GradientDrawable off = new GradientDrawable();
        off.setColor(Color.TRANSPARENT);
        off.setCornerRadius(dp(8));
        StateListDrawable sl = new StateListDrawable();
        sl.addState(new int[]{android.R.attr.state_focused}, on);
        sl.addState(new int[]{android.R.attr.state_pressed}, on);
        sl.addState(new int[]{}, off);
        return sl;
    }

    private boolean isFocusTarget(View v) {
        return v.isClickable() && v.isEnabled() && v.getVisibility() == View.VISIBLE
                && !hasFocusTargetChild(v);
    }

    private boolean hasFocusTargetChild(View v) {
        if (!(v instanceof ViewGroup)) return false;
        ViewGroup g = (ViewGroup) v;
        for (int i = 0; i < g.getChildCount(); i++) {
            View c = g.getChildAt(i);
            if (isFocusTarget(c)) return true;
        }
        return false;
    }

    /** 记住焦点落在哪个键上：键盘重绘（切大小写、换分类）后能回到同一个位置。 */
    private final View.OnFocusChangeListener focusMemo = (x, hasFocus) -> {
        if (!hasFocus) return;
        CharSequence t = x instanceof TextView ? ((TextView) x).getText() : null;
        if (t != null) lastFocusLabel = t.toString();
    };

    /** 把一个可点的格子挂上焦点能力 + 焦点框。 */
    private void prepFocus(View v) {
        if (v.getForeground() == null) v.setForeground(focusRing(cAccent));
        if (!v.isFocusable()) v.setFocusable(true);
        // 电视上系统一直处于「触摸模式」，只加 focusable 是拿不到焦点的（遥控器按了没反应）
        if (tv && !v.isFocusableInTouchMode()) v.setFocusableInTouchMode(true);
        if (Build.VERSION.SDK_INT >= 26) v.setDefaultFocusHighlightEnabled(false);
        v.setOnFocusChangeListener(focusMemo);
    }

    private static boolean isHorizontalGroup(View v) {
        return v instanceof LinearLayout
                && ((LinearLayout) v).getOrientation() == LinearLayout.HORIZONTAL;
    }

    /** 一行里所有格子，从左到右（横向滚动条里的内容算同一行）。 */
    private void flatRow(View v, List<View> out) {
        if (v.getVisibility() != View.VISIBLE) return;
        if (isFocusTarget(v)) {
            prepFocus(v);
            out.add(v);
            return;
        }
        if (!(v instanceof ViewGroup)) return;
        ViewGroup g = (ViewGroup) v;
        for (int i = 0; i < g.getChildCount(); i++) flatRow(g.getChildAt(i), out);
    }

    /** 容器拆成若干行：竖着的容器每个子项各算一行，横着的容器合并成一行。 */
    private void rowsOf(View v, List<List<View>> out) {
        if (v == null || v.getVisibility() != View.VISIBLE) return;
        if (isHorizontalGroup(v)) {
            List<View> row = new ArrayList<>();
            flatRow(v, row);
            if (!row.isEmpty()) out.add(row);
            return;
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) rowsOf(g.getChildAt(i), out);
            return;
        }
        if (isFocusTarget(v)) {
            prepFocus(v);
            List<View> one = new ArrayList<>();
            one.add(v);
            out.add(one);
        }
    }

    /** 重新扫描行 → 分配 id → 接上下左右。 */
    private void collectRows() {
        if (rootView == null) return;
        navRows.clear();
        navKeyStart = 0;
        // 顶部那一行：候选栏盖住工具栏的时候，方向键只能到候选词
        if (page == PAGE_KEY) {
            boolean cand = candidateBarWrap != null
                    && candidateBarWrap.getVisibility() == View.VISIBLE;
            List<View> head = new ArrayList<>();
            flatRow(cand ? candidateRow : toolbarBar, head);
            if (!head.isEmpty()) navRows.add(head);
        } else {
            List<View> head = new ArrayList<>();
            flatRow(titleBar, head);
            if (!head.isEmpty()) navRows.add(head);
        }
        navKeyStart = navRows.size();
        if (keyboardArea != null) {
            List<List<View>> rows = new ArrayList<>();
            for (int i = 0; i < keyboardArea.getChildCount(); i++) {
                rowsOf(keyboardArea.getChildAt(i), rows);
            }
            navRows.addAll(rows);
        }
        for (List<View> row : navRows) {
            for (View v : row) {
                if (v.getId() == View.NO_ID) v.setId(View.generateViewId());
            }
        }
        for (int r = 0; r < navRows.size(); r++) {
            List<View> row = navRows.get(r);
            List<View> up = r > 0 ? navRows.get(r - 1) : null;
            List<View> down = r + 1 < navRows.size() ? navRows.get(r + 1) : null;
            for (int i = 0; i < row.size(); i++) {
                View v = row.get(i);
                v.setNextFocusLeftId(i > 0 ? row.get(i - 1).getId() : v.getId());
                v.setNextFocusRightId(i + 1 < row.size() ? row.get(i + 1).getId() : v.getId());
                v.setNextFocusUpId(up == null ? v.getId()
                        : up.get(Math.min(i, up.size() - 1)).getId());
                v.setNextFocusDownId(down == null ? v.getId()
                        : down.get(Math.min(i, down.size() - 1)).getId());
            }
        }
    }

    /** 键盘本体第一个格子：进输入法时把焦点放这儿，遥控器一按就有反应。 */
    private View firstKeyView() {
        for (int r = navKeyStart; r < navRows.size(); r++) {
            List<View> row = navRows.get(r);
            if (!row.isEmpty()) return row.get(0);
        }
        return null;
    }

    /** 焦点落回来：优先回上次那个键，找不到就落在键盘第一格。 */
    private void ensureFocus(boolean force) {
        if (rootView == null) return;
        if (!force && !tv) return;
        View focused = rootView.findFocus();
        if (focused != null && focused != rootView) return;
        if (lastFocusLabel != null) {
            for (List<View> row : navRows) {
                for (View v : row) {
                    if (v instanceof TextView && lastFocusLabel.contentEquals(((TextView) v).getText())
                            && v.requestFocus()) {
                        return;
                    }
                }
            }
        }
        View first = firstKeyView();
        if (first != null && first.requestFocus()) return;
        rootView.requestFocus();
    }

    /** 工具栏一项：图标 + 小字，等分宽度。 */
    private View toolItem(View icon, String label, View.OnClickListener listener) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setLayoutParams(new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.MATCH_PARENT, 1));
        box.addView(icon);
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextSize(10);
        tv.setTextColor(cText);
        tv.setGravity(Gravity.CENTER);
        box.addView(tv);
        box.setOnClickListener(listener);
        return box;
    }

    private View iconText(String s) {
        TextView tv = new TextView(this);
        tv.setText(s);
        tv.setTextSize(18);
        tv.setGravity(Gravity.CENTER);
        tv.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(22)));
        return tv;
    }

    /** 首行第一个按钮：用应用图标（蓝底三条白线），和桌面图标一致。 */
    private View appIconView() {
        ImageView iv = new ImageView(this);
        iv.setImageResource(R.drawable.ic_app_lines);
        iv.setColorFilter(Color.WHITE);
        GradientDrawable g = new GradientDrawable();
        g.setColor(cAccent);
        g.setCornerRadius(dp(5));
        iv.setBackground(g);
        iv.setPadding(dp(4), dp(4), dp(4), dp(4));
        iv.setLayoutParams(new LinearLayout.LayoutParams(dp(20), dp(20)));
        return iv;
    }

    @Override
    public void onStartInputView(EditorInfo info, boolean restarting) {
        super.onStartInputView(info, restarting);
        page = PAGE_KEY;
        associating = false;
        assocSteps = 0;
        assocBase = "";
        // 上次没上屏的编码不留到这次，重新进入键盘一律从干净状态开始
        composing.setLength(0);
        assocChain = "";
        clearWordLearn();
        // 刚做过云同步：把内存里的词频和自造词换成本地新数据
        if (SyncClient.reloadNeeded) {
            SyncClient.reloadNeeded = false;
            loadUserFreq();
            loadUserWords();
        }
        // 上次后台加载失败（多是内存紧张），这次弹键盘再试一次
        if (dictFailed && !dictReady) {
            dictFailed = false;
            startDictLoad();
        }
        stopVoice();
        voiceStatus = "";
        voicePartial = "";
        captureClip();
        // 每次弹出键盘都重读皮肤清单：设置页刚导入的搜狗皮肤立刻能看到
        String beforeSkin = skinId;
        loadSkins();
        if (!beforeSkin.equals(skinId)) {
            refreshChromeColors();
            buildKeyboard();
        }
        String saved = prefs.getString(KEY_MODE, "stroke");
        if (!saved.equals(mode)) {
            mode = saved;
            composing.setLength(0);
            buildKeyboard();
        }
        // 数字 / 电话类输入框直接弹九宫格
        if (info != null) {
            int cls = info.inputType & InputType.TYPE_MASK_CLASS;
            boolean numeric = cls == InputType.TYPE_CLASS_NUMBER
                    || cls == InputType.TYPE_CLASS_PHONE;
            if (numeric && page != PAGE_NUM) {
                page = PAGE_NUM;
                buildKeyboard();
            }
        }
        updateCandidates();
        // 遥控器 / 实体键盘：进来先给键盘一个焦点，第一下方向键才有的走
        if (rootView != null) {
            rootView.post(() -> {
                collectRows();
                ensureFocus(false);
            });
        }
    }

    /** 电视上键盘占满下半屏时不要把应用顶掉：强制不用全屏编辑模式。 */
    @Override
    public boolean onEvaluateFullscreenMode() {
        return false;
    }

    /**
     * 电视上遥控器经常被系统识别成「硬件键盘」，AOSP 的默认实现遇到硬件键盘就直接
     * 拒绝弹软键盘（正是「点输入框没反应」的根因）。电视版一律强制显示。
     */
    @Override
    public boolean onShowInputRequested(int flags, boolean configChange) {
        if (tv) return true;
        return super.onShowInputRequested(flags, configChange);
    }

    /** 同上：硬件键盘接上时系统默认不显示输入区，电视上要无视这个判断。 */
    @Override
    public boolean onEvaluateInputViewShown() {
        if (tv) return true;
        return super.onEvaluateInputViewShown();
    }

    /**
     * 电视专用：键盘弹出后，把系统给键盘窗口的焦点补一次。
     * 注意不能去掉窗口的 FLAG_NOT_FOCUSABLE——去掉之后键盘会把应用窗口的焦点抢走，
     * 应用一失焦系统又把键盘收起，表现就是「闪一下就没了」。
     */
    private void grabKeyFocus() {
        if (!tv || rootView == null) return;
        try {
            if (navRows.isEmpty()) collectRows();
            ensureFocus(false);
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void onWindowShown() {
        super.onWindowShown();
        grabKeyFocus();
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (handleHardwareKey(keyCode, event)) {
            hwKey = keyCode;
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    public boolean onKeyUp(int keyCode, KeyEvent event) {
        if (hwKey == keyCode) {
            hwKey = 0;
            return true;
        }
        return super.onKeyUp(keyCode, event);
    }

    private boolean isPasswordField(EditorInfo info) {
        if (info == null) return false;
        int type = info.inputType;
        int cls = type & InputType.TYPE_MASK_CLASS;
        if (cls == InputType.TYPE_CLASS_NUMBER || cls == InputType.TYPE_CLASS_PHONE) return true;
        int variation = type & InputType.TYPE_MASK_VARIATION;
        return cls == InputType.TYPE_CLASS_TEXT
                && (variation == InputType.TYPE_TEXT_VARIATION_PASSWORD
                || variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                || variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD);
    }

    /**
     * 实体键盘 / 带键盘的遥控器（电视盒子很常见）：
     * 中文模式下字母不进文本框，先拼进编码里；英文模式原样交给应用。
     * 退格、空格、回车在有编码时也在这里消化，不然会出现「框里打了字母又跳出空格」。
     */
    private boolean handleHardwareKey(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (page != PAGE_KEY) {
                closeToKeyboard();
                return true;
            }
            if (associating) {
                associating = false;
                assocBase = "";
                assocSteps = 0;
                updateCandidates();
                return true;
            }
            if (composing.length() > 0) {
                composing.setLength(0);
                updateCandidates();
                return true;
            }
            // 键盘已经没东西可退，返回键交还给应用
            return false;
        }
        if (page != PAGE_KEY) return false;

        boolean typing = composing.length() > 0;
        if (keyCode == KeyEvent.KEYCODE_DEL) {
            if (typing || associating) {
                backspace();
                return true;
            }
            return false;
        }
        if (keyCode == KeyEvent.KEYCODE_SPACE || keyCode == KeyEvent.KEYCODE_ENTER
                || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER) {
            if (typing) {
                commitFirstOrSpace();
                return true;
            }
            return false;
        }
        if (isPasswordField(getCurrentInputEditorInfo())) return false;
        if (english) return false;

        boolean chinese = "pinyin".equals(mode) || "shuangpin".equals(mode)
                || "wubi".equals(mode) || "pinyin9".equals(mode);
        if (!chinese) return false;

        if (keyCode >= KeyEvent.KEYCODE_A && keyCode <= KeyEvent.KEYCODE_Z) {
            String s = String.valueOf((char) ('a' + (keyCode - KeyEvent.KEYCODE_A)));
            // 九键只认数字，字母先按九宫格映射过去
            onInput("pinyin9".equals(mode) ? Dictionary.toT9(s) : s);
            return true;
        }
        if ("pinyin9".equals(mode) && keyCode >= KeyEvent.KEYCODE_0
                && keyCode <= KeyEvent.KEYCODE_9) {
            onInput(String.valueOf(keyCode - KeyEvent.KEYCODE_0));
            return true;
        }
        return false;
    }

    @Override
    public void onFinishInput() {
        stopVoice();
        savePhraseCounts();
        // 收键盘时把攒着的词频落盘，避免进程被回收时丢数据
        if (freqDirty) saveUserFreq();
        super.onFinishInput();
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    /** 重新读皮肤清单：内置 8 套来自 assets，导入的搜狗皮肤来自 filesDir/skins。 */
    private void loadSkins() {
        skins = SkinStore.load(this);
        skinId = prefs.getString(KEY_SKIN_ID, "");
        if (skinId.isEmpty()) {
            // 老版本存的是皮肤序号，这里迁移成 id
            int old = prefs.getInt(KEY_SKIN, 0);
            skinId = skins.get(Math.max(0, Math.min(old, skins.size() - 1))).id;
            prefs.edit().putString(KEY_SKIN_ID, skinId).apply();
        } else if (findSkin(skinId) == null) {
            skinId = skins.get(0).id;
        }
        applySkin();
    }

    private Skin findSkin(String id) {
        for (Skin s : skins) if (s.id.equals(id)) return s;
        return null;
    }

    private Skin currentSkin() {
        Skin s = findSkin(skinId);
        if (s != null) return s;
        if (skins.isEmpty()) skins = SkinStore.load(this);
        return skins.get(0);
    }

    private void applySkin() {
        String[] c = currentSkin().colors();
        cKbBg = Color.parseColor(c[0]);
        cKeyBg = Color.parseColor(c[1]);
        cGrayBg = Color.parseColor(c[2]);
        cStroke = Color.parseColor(c[3]);
        cText = Color.parseColor(c[4]);
        cAccent = Color.parseColor(c[5]);
        applyPanelBg();
    }

    /** 键盘底：有背景图就铺图，否则用纯色。 */
    private void applyPanelBg() {
        if (panel == null) return;
        String img = currentSkin().bgImage;
        if (img != null && !img.isEmpty()) {
            Bitmap bm = BitmapFactory.decodeFile(img);
            if (bm != null) {
                BitmapDrawable bd = new BitmapDrawable(getResources(), bm);
                bd.setGravity(Gravity.FILL);
                panel.setBackground(bd);
                return;
            }
        }
        panel.setBackgroundColor(cKbBg);
    }

    private void openSettings() {
        Intent i = new Intent(this, SettingsActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(i);
    }

    /** 语音需要麦克风权限：带上标记跳设置页申请。 */
    private void openSettingsForMic() {
        Intent i = new Intent(this, SettingsActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        i.putExtra("request_mic", true);
        startActivity(i);
    }

    private void closeToKeyboard() {
        stopVoice();
        page = PAGE_KEY;
        associating = false;
        assocSteps = 0;
        composing.setLength(0);
        buildKeyboard();
        updateCandidates();
    }

    // ---------------- 页面切换 ----------------

    private void openPanel() {
        page = PAGE_PANEL;
        associating = false;
        composing.setLength(0);
        buildKeyboard();
        updateCandidates();
    }

    private void openImePanel() {
        page = PAGE_IME;
        associating = false;
        composing.setLength(0);
        buildKeyboard();
        updateCandidates();
    }

    private void openEmoji() {
        page = PAGE_EMOJI;
        associating = false;
        composing.setLength(0);
        buildKeyboard();
        updateCandidates();
    }

    private void openPhrase() {
        page = PAGE_PHRASE;
        associating = false;
        composing.setLength(0);
        buildKeyboard();
        updateCandidates();
    }

    private void openSkinPage() {
        page = PAGE_SKIN;
        buildKeyboard();
        updateCandidates();
    }

    private void openLayoutPage() {
        page = PAGE_LAYOUT;
        buildKeyboard();
        updateCandidates();
    }

    private void openAbout() {
        page = PAGE_ABOUT;
        buildKeyboard();
        updateCandidates();
    }

    private void openSymbols() {
        openSymbolsTab(0);
    }

    /** 候选行最右的倒三角：把这一码的全部候选铺成一页，而不是收起键盘。 */
    private void openMoreCandidates() {
        if (composing.length() == 0) return;
        page = PAGE_MORE;
        associating = false;
        buildKeyboard();
        updateCandidates();
    }

    private void closeMoreCandidates() {
        page = PAGE_KEY;
        buildKeyboard();
        updateCandidates();
    }

    /** 九宫格数字键盘：1-9 在中间三列，0 在第四行正中，两边是功能键。 */
    private void openNumberPad() {
        page = PAGE_NUM;
        associating = false;
        composing.setLength(0);
        buildKeyboard();
        updateCandidates();
    }

    private void openSymbolsTab(int tab) {
        associating = false;
        page = PAGE_SYMBOL;
        symbolTab = tab;
        if (tab == 0) symbolTabScrollX = 0;
        composing.setLength(0);
        buildKeyboard();
        updateCandidates();
    }

    private void closeSymbols() {
        closeToKeyboard();
    }

    private void openClipboard() {
        page = PAGE_CLIP;
        associating = false;
        composing.setLength(0);
        captureClip();
        buildKeyboard();
        updateCandidates();
    }

    private void closeClipboard() {
        closeToKeyboard();
    }

    private void onPanelItem(int idx) {
        switch (idx) {
            case 0: openSettings(); break;
            case 1: openPhrase(); break;
            case 2: openClipboard(); break;
            case 3: startVoice(); break;
            case 4: openSkinPage(); break;
            case 5: openLayoutPage(); break;
            case 6: openSymbols(); break;
            case 7: openEmoji(); break;
            case 8: openImePanel(); break;
            case 9: doCloudSync(); break;
            default: openAbout(); break;
        }
    }

    // ---------------- 键盘内云同步 ----------------

    /** 同步正在进行：避免连点触发多次合并（KV 同一键每秒只能写一次）。 */
    private boolean syncing = false;
    /** 同步结果先临时顶在标题栏上，几秒后再还原成面板标题。 */
    private final Runnable restorePanelTitle = () -> {
        if (page == PAGE_PANEL && titleView != null) {
            titleView.setTextColor(cText);
            titleView.setText(pageTitle());
        }
    };

    /**
     * 面板里点「同步数据」：一键把词频/常用语/自造词跟云端双向合并。
     * 成功和失败都给明确反馈——标题栏写结果，Toast 再提示一次（面板挡住键盘时也能看见）。
     */
    private void doCloudSync() {
        if (syncing) {
            Toast.makeText(this, "正在同步，稍等一下", Toast.LENGTH_SHORT).show();
            return;
        }
        String url = prefs.getString("cf_url", "").trim();
        // Token 可以不填：Worker 没设 SYNC_TOKEN 时就是免密模式
        if (url.isEmpty()) {
            Toast.makeText(this, "还没配置：先去设置里填 Worker 网址（Token 可留空）", Toast.LENGTH_LONG).show();
            openSettings();
            return;
        }
        syncing = true;
        showSyncBanner("⏳ 正在同步…", false);
        Toast.makeText(this, "正在同步…", Toast.LENGTH_SHORT).show();
        SyncClient.syncAsync(this, (ok, msg) -> {
            syncing = false;
            if (ok) {
                // 云端数据已经写回 prefs，立刻换到内存：不用等下次弹键盘
                loadUserFreq();
                loadUserWords();
                SyncClient.reloadNeeded = false;
                showSyncBanner("✅ " + msg, true);
            } else {
                showSyncBanner("❌ 同步失败：" + msg, false);
            }
            Toast.makeText(this, (ok ? "✅ " : "❌ ") + msg,
                    ok ? Toast.LENGTH_SHORT : Toast.LENGTH_LONG).show();
        });
    }

    /** 标题栏临时显示同步进度/结果；6 秒后自己退回面板标题。 */
    private void showSyncBanner(String text, boolean ok) {
        if (page != PAGE_PANEL || titleView == null) return;
        titleView.setTextColor(ok ? cAccent : Color.parseColor("#D9534F"));
        titleView.setText(text);
        uiHandler.removeCallbacks(restorePanelTitle);
        uiHandler.postDelayed(restorePanelTitle, 6000);
    }

    private void switchInputMode(String key) {
        switch (key) {
            case "wubi":
            case "shuangpin":
            case "pinyin9":
                mode = key;
                english = false;
                prefs.edit().putString(KEY_MODE, mode).apply();
                closeToKeyboard();
                break;
            case "stroke":
                mode = "stroke";
                english = false;
                prefs.edit().putString(KEY_MODE, mode).apply();
                closeToKeyboard();
                break;
            case "pinyin":
                mode = "pinyin";
                english = false;
                prefs.edit().putString(KEY_MODE, mode).apply();
                closeToKeyboard();
                break;
            case "english":
                english = true;
                enUpper = false;
                closeToKeyboard();
                break;
            case "symbol":
                openSymbols();
                break;
            case "emoji":
                openEmoji();
                break;
            case "voice":
                startVoice();
                break;
            case "clip":
                openClipboard();
                break;
            default:
                openPhrase();
                break;
        }
    }

    private void toggleMode() {
        page = PAGE_KEY;
        associating = false;
        english = false;
        mode = "stroke".equals(mode) ? "pinyin" : "stroke";
        composing.setLength(0);
        buildKeyboard();
        updateCandidates();
    }

    private void toggleEnglish() {
        page = PAGE_KEY;
        associating = false;
        english = !english;
        // 英文键盘一律从小写开始，不沿用上次大写状态
        enUpper = false;
        composing.setLength(0);
        buildKeyboard();
        updateCandidates();
    }

    // ---------------- 通用视图 ----------------

    private LinearLayout newRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(sidePad(), 0, sidePad(), 0);
        row.setGravity(Gravity.CENTER_VERTICAL);
        keyboardArea.addView(row, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(keyHeight)));
        return row;
    }

    private View spacer(int weight) {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(0, dp(keyHeight - 4), weight));
        return v;
    }

    private TextView key(String label, String code, int weight, View.OnClickListener special) {
        TextView b = new TextView(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(label.length() > 2 ? 14 : 20);
        b.setTextColor(cText);
        b.setMinWidth(0);
        b.setMinHeight(0);
        b.setPadding(0, 0, 0, 0);
        // 所有按键统一文字渲染方式，避免两行/单行键的文字基线不齐
        b.setSingleLine(false);
        b.setMaxLines(2);
        // 居中是水平+垂直都要：原生按钮控件默认带 letterSpacing（材质的 textAppearanceButton
        // 是 0.089em），会让整行字偏左，这里清零；再去掉字体自带的上下留白，
        // 让 CJK 字形也按字形盒居中，而不是按 ascent/descent 居中。
        b.setLetterSpacing(0f);
        b.setIncludeFontPadding(false);
        b.setGravity(Gravity.CENTER);
        b.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        b.setLineSpacing(0, 0.9f);
        GradientDrawable g = new GradientDrawable();
        g.setColor(cKeyBg);
        g.setCornerRadius(dp(8));
        g.setStroke(1, cStroke);
        b.setBackground(g);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(keyHeight - 4), weight);
        lp.setMargins(dp(2), dp(2), dp(2), dp(2));
        b.setLayoutParams(lp);
        if (special != null) b.setOnClickListener(special);
        else if (code != null) b.setOnClickListener(v -> onInput(code));
        return b;
    }

    /** 搜狗键面：上行灰色小数字角标，下行黑色大笔画字；长按出数字。 */
    private TextView numKey(String num, String symbol, String code) {
        String text = num + "\n" + symbol;
        TextView b = key(text, null, 3, null);
        if (code != null) b.setOnClickListener(v -> onInput(code));
        b.setSingleLine(false);
        b.setMaxLines(2);
        b.setGravity(Gravity.CENTER);
        b.setLineSpacing(0, 0.9f);
        b.setTextSize(symbol.length() > 1 ? 15 : 20);
        SpannableString s = new SpannableString(text);
        s.setSpan(new RelativeSizeSpan(0.5f), 0, num.length(),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        s.setSpan(new ForegroundColorSpan(cText == Color.parseColor("#1A1A1A")
                ? Color.parseColor("#9AA0A8") : cText), 0, num.length(),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        b.setText(s);
        b.setOnLongClickListener(v -> {
            commit(num);
            return true;
        });
        return b;
    }

    /** 搜狗的功能键（标点列、退格/换行、底行）是浅灰底，与白色笔画键分组。 */
    private TextView grayKey(String label, int weight, View.OnClickListener listener) {
        TextView b = key(label, null, weight, listener);
        GradientDrawable g = new GradientDrawable();
        g.setColor(cGrayBg);
        g.setCornerRadius(dp(8));
        b.setBackground(g);
        return b;
    }

    private TextView blueKey(String label, int weight, View.OnClickListener listener) {
        TextView b = key(label, null, weight, listener);
        GradientDrawable g = new GradientDrawable();
        g.setColor(cAccent);
        g.setCornerRadius(dp(8));
        b.setBackground(g);
        b.setTextColor(Color.WHITE);
        // 蓝底上用白框，遥控器焦点才看得出来
        b.setForeground(focusRing(Color.WHITE));
        return b;
    }

    /** 键面文字用大写字母，编码仍按小写提交。 */
    private static String upper(char c) {
        return String.valueOf(Character.toUpperCase(c));
    }

    /** 笔画码在编码区显示成笔画符号，不再显示 h/s/p/n/z 字母。 */
    private String prettyCode(String code) {
        StringBuilder sb = new StringBuilder();
        for (char c : code.toCharArray()) {
            switch (c) {
                case 'h': sb.append('一'); break;
                case 's': sb.append('丨'); break;
                case 'p': sb.append('丿'); break;
                case 'n': sb.append('丶'); break;
                case 'z': sb.append('∠'); break;
                default: sb.append(c);
            }
        }
        return sb.toString();
    }

    /** 退格：短按删一个笔画码，长按一次清空（搜狗同款）。 */
    private TextView backspaceKey(int weight) {
        TextView b = grayKey("⌫", weight, v -> backspace());
        b.setOnLongClickListener(v -> {
            composing.setLength(0);
            updateCandidates();
            return true;
        });
        return b;
    }

    /** 面板里的大格子：图标 + 名称。 */
    private View tile(String icon, String label, boolean active, View.OnClickListener listener) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        GradientDrawable g = new GradientDrawable();
        g.setColor(active ? cAccent : cKeyBg);
        g.setCornerRadius(dp(10));
        g.setStroke(1, active ? cAccent : cStroke);
        box.setBackground(g);
        if (active) box.setForeground(focusRing(Color.WHITE));
        TextView ic = new TextView(this);
        ic.setText(icon);
        ic.setTextSize(icon.length() > 3 ? 14 : (icon.length() > 1 ? 19 : 21));
        ic.setGravity(Gravity.CENTER);
        ic.setTextColor(active ? Color.WHITE : cText);
        box.addView(ic);
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextSize(11);
        tv.setTextColor(active ? Color.WHITE : cText);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(0, dp(3), 0, 0);
        box.addView(tv);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.MATCH_PARENT, 1);
        lp.setMargins(dp(3), dp(3), dp(3), dp(3));
        box.setLayoutParams(lp);
        box.setOnClickListener(listener);
        return box;
    }

    private LinearLayout panelRow(int height) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(sidePad(), 0, sidePad(), 0);
        keyboardArea.addView(row, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(height)));
        return row;
    }

    // ---------------- 各页面 ----------------

    /** 设置面板：两行，每行 5 个。整块高度与键盘一致（4 行按键）。 */
    private void buildPanelPage() {
        int rowH = keyHeight * 3 / 2;
        // 6 列 2 行：跟「输入方式」面板一致，多出来的一格留空
        for (int r = 0; r < 2; r++) {
            LinearLayout row = panelRow(rowH);
            for (int c = 0; c < 6; c++) {
                final int idx = r * 6 + c;
                if (idx >= PANEL_ITEMS.length) {
                    row.addView(blankTile());
                    continue;
                }
                row.addView(tile(PANEL_ITEMS[idx][0], PANEL_ITEMS[idx][1], false,
                        v -> onPanelItem(idx)));
            }
        }
        LinearLayout bottom = newRow();
        bottom.addView(grayKey("返回键盘", 4, v -> closeToKeyboard()));
        bottom.addView(grayKey("收起", 2, v -> requestHideSelf(0)));
    }

    /** 输入方式面板：笔画 / 拼音 / 英文 / 符号 / 表情 / 语音 / 剪贴板 / 常用语。 */
    private void buildImePanelPage() {
        int rowH = keyHeight * 3 / 2;
        int current;
        if (english) current = 5;
        else if ("wubi".equals(mode)) current = 0;
        else if ("stroke".equals(mode)) current = 1;
        else if ("shuangpin".equals(mode)) current = 3;
        else if ("pinyin9".equals(mode)) current = 4;
        else current = 2;
        for (int r = 0; r < 2; r++) {
            LinearLayout row = panelRow(rowH);
            for (int c = 0; c < 6; c++) {
                final int idx = r * 6 + c;
                if (idx >= INPUT_MODES.length) {
                    row.addView(blankTile());
                    continue;
                }
                row.addView(tile(INPUT_MODES[idx][0], INPUT_MODES[idx][1], idx == current,
                        v -> switchInputMode(INPUT_MODES[idx][2])));
            }
        }
        LinearLayout bottom = newRow();
        bottom.addView(grayKey("返回键盘", 4, v -> closeToKeyboard()));
        bottom.addView(grayKey("收起", 2, v -> requestHideSelf(0)));
    }

    private View blankTile() {
        View v = new View(this);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.MATCH_PARENT, 1);
        lp.setMargins(dp(3), dp(3), dp(3), dp(3));
        v.setLayoutParams(lp);
        return v;
    }

    /** 表情页：分类标签 + 6 列表情网格 + 返回/退格/空格/确定。 */
    private void buildEmojiPage() {
        HorizontalScrollView tabs = new HorizontalScrollView(this);
        tabs.setBackgroundColor(cKeyBg);
        LinearLayout tabRow = new LinearLayout(this);
        tabRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < emojiTabs.length; i++) {
            TextView tv = new TextView(this);
            tv.setText(emojiTabs[i]);
            tv.setTextSize(14);
            tv.setPadding(dp(12), dp(7), dp(12), dp(7));
            if (i == emojiTab) {
                GradientDrawable g = new GradientDrawable();
                g.setColor(cAccent);
                g.setCornerRadius(dp(14));
                tv.setBackground(g);
                tv.setTextColor(Color.WHITE);
                tv.setForeground(focusRing(Color.WHITE));
            } else {
                tv.setTextColor(cText);
            }
            final int idx = i;
            tv.setOnClickListener(v -> {
                emojiTabScrollX = tabs.getScrollX();
                emojiTab = idx;
                buildKeyboard();
                updateCandidates();
            });
            tabRow.addView(tv);
        }
        tabs.addView(tabRow);
        keyboardArea.addView(tabs, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(40)));
        // 分类栏位置固定：点分类只换下面的表情，分类条本身不跟着滚
        final int savedScroll = emojiTabScrollX;
        tabs.post(() -> tabs.scrollTo(savedScroll, 0));

        ScrollView sv = new ScrollView(this);
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        String[] items = emojis[emojiTab].trim().split(" ");
        // 颜文字比单个表情宽得多：一行两个、字号降下来，不然全被截成省略号
        boolean kaomoji = "颜文字".equals(emojiTabs[emojiTab]);
        int cols = kaomoji ? 2 : 6;
        LinearLayout row = null;
        for (int i = 0; i < items.length; i++) {
            if (i % cols == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setPadding(sidePad(), 0, sidePad(), 0);
                row.setGravity(Gravity.CENTER_VERTICAL);
                grid.addView(row, new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, dp(keyHeight)));
            }
            final String em = items[i];
            TextView cell = key(em, null, 1, v -> commit(em));
            if (kaomoji) cell.setTextSize(12);
            row.addView(cell);
        }
        if (row != null) {
            int rest = items.length % cols;
            for (int i = rest; i < cols && rest != 0; i++) row.addView(spacer(1));
        }
        sv.addView(grid);
        // 底部那行（返回/删除/空格/确定）已去掉，靠顶部「← 键盘」返回；省下的高度给表情网格
        keyboardArea.addView(sv, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(keyHeight * 4)));
    }

    /** 符号面板：顶部分类切换 + 可滚动符号网格 + 返回/确定。 */
    private void buildSymbolKeyboard() {
        HorizontalScrollView tabs = new HorizontalScrollView(this);
        tabs.setBackgroundColor(cKeyBg);
        LinearLayout tabRow = new LinearLayout(this);
        tabRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < SYMBOL_TABS.length; i++) {
            TextView tv = new TextView(this);
            tv.setText(SYMBOL_TABS[i]);
            tv.setTextSize(14);
            tv.setPadding(dp(12), dp(7), dp(12), dp(7));
            if (i == symbolTab) {
                GradientDrawable g = new GradientDrawable();
                g.setColor(cAccent);
                g.setCornerRadius(dp(14));
                tv.setBackground(g);
                tv.setTextColor(Color.WHITE);
                tv.setForeground(focusRing(Color.WHITE));
            } else {
                tv.setTextColor(cText);
            }
            final int idx = i;
            tv.setOnClickListener(v -> {
                // 记住分类栏滚动位置，切换后停在当前分类而不是跳回「常用」
                symbolTabScrollX = tabs.getScrollX();
                symbolTab = idx;
                buildKeyboard();
                updateCandidates();
            });
            tabRow.addView(tv);
        }
        tabs.addView(tabRow);
        keyboardArea.addView(tabs, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(40)));
        // 分类栏位置固定：点分类只换下面的符号，分类条本身不跟着滚
        final int savedScroll = symbolTabScrollX;
        tabs.post(() -> tabs.scrollTo(savedScroll, 0));

        ScrollView sv = new ScrollView(this);
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        String[] items = symbolsForTab(symbolTab);
        LinearLayout row = null;
        for (int i = 0; i < items.length; i++) {
            if (i % 5 == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setPadding(sidePad(), 0, sidePad(), 0);
                row.setGravity(Gravity.CENTER_VERTICAL);
                grid.addView(row, new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, dp(keyHeight)));
            }
            final String sym = items[i];
            row.addView(key(sym, null, 2, v -> {
                noteSymbol(sym);
                commit(sym);
            }));
        }
        if (row != null) {
            int rest = items.length % 5;
            for (int i = rest; i < 5 && rest != 0; i++) row.addView(spacer(2));
        }
        sv.addView(grid);
        // 底部那行已去掉，靠顶部「← 键盘」返回；省下的高度多显示一行符号
        keyboardArea.addView(sv, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(keyHeight * 4)));
    }

    private void buildClipboardKeyboard() {
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setBackgroundColor(cKeyBg);
        head.setPadding(dp(6), dp(4), dp(6), dp(4));
        TextView label = new TextView(this);
        label.setText("剪贴板 " + clipHistory.size() + "/" + CLIP_LIMIT);
        label.setTextColor(cAccent);
        label.setTextSize(14);
        label.setLayoutParams(new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        head.addView(label);
        TextView clear = new TextView(this);
        clear.setText("清空");
        clear.setTextColor(cText);
        clear.setTextSize(13);
        clear.setPadding(dp(8), dp(4), dp(8), dp(4));
        clear.setOnClickListener(v -> {
            clipHistory.clear();
            saveClipHistory();
            buildKeyboard();
            updateCandidates();
        });
        head.addView(clear);
        keyboardArea.addView(head, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(40)));

        ScrollView sv = new ScrollView(this);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        if (clipHistory.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("复制任意文字后会自动记录，最多保存 200 条");
            empty.setTextColor(cText);
            empty.setPadding(dp(12), dp(20), dp(12), dp(20));
            list.addView(empty);
        } else {
            for (String s : clipHistory) {
                LinearLayout item = new LinearLayout(this);
                item.setOrientation(LinearLayout.HORIZONTAL);
                item.setPadding(dp(6), dp(2), dp(6), dp(2));
                TextView tv = new TextView(this);
                tv.setText(s.length() > 40 ? s.substring(0, 40) + "…" : s);
                tv.setTextSize(16);
                tv.setTextColor(cText);
                tv.setPadding(dp(8), dp(10), dp(8), dp(10));
                tv.setLayoutParams(new LinearLayout.LayoutParams(0,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 1));
                final String full = s;
                tv.setOnClickListener(v -> commitPlain(full));
                item.addView(tv);
                TextView del = new TextView(this);
                del.setText("×");
                del.setTextSize(18);
                del.setTextColor(cText);
                del.setPadding(dp(12), dp(8), dp(12), dp(8));
                del.setOnClickListener(v -> {
                    clipHistory.remove(full);
                    saveClipHistory();
                    buildKeyboard();
                    updateCandidates();
                });
                item.addView(del);
                list.addView(item, new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT));
            }
        }
        sv.addView(list);
        keyboardArea.addView(sv, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(keyHeight * 3)));

        LinearLayout bottom = newRow();
        bottom.addView(grayKey("返回", 2, v -> closeClipboard()));
        bottom.addView(backspaceKey(2));
        bottom.addView(grayKey("空格", 4, v -> commit(" ")));
        bottom.addView(blueKey("确定", 2, v -> closeClipboard()));
    }

    // ---------------- 最近用过的符号 ----------------

    private void loadRecentSymbols() {
        recentSymbols.clear();
        String raw = prefs.getString(KEY_RECENT_SYMBOLS, "");
        if (raw.isEmpty()) return;
        for (String s : raw.split("\u0001")) {
            if (!s.isEmpty() && !recentSymbols.contains(s)) recentSymbols.add(s);
        }
    }

    private void saveRecentSymbols() {
        StringBuilder sb = new StringBuilder();
        for (String s : recentSymbols) {
            if (sb.length() > 0) sb.append('\u0001');
            sb.append(s);
        }
        prefs.edit().putString(KEY_RECENT_SYMBOLS, sb.toString()).apply();
    }

    /** 点过的符号插到最前，最多留 30 个；下次打开符号页就在「常用」第一排。 */
    private void noteSymbol(String sym) {
        if (sym == null || sym.isEmpty()) return;
        recentSymbols.remove(sym);
        recentSymbols.add(0, sym);
        while (recentSymbols.size() > RECENT_SYMBOL_LIMIT) {
            recentSymbols.remove(recentSymbols.size() - 1);
        }
        saveRecentSymbols();
    }

    /** 常用分类：最近用过的排前面，其余照原顺序补在后面。 */
    private String[] symbolsForTab(int tab) {
        String[] base = SYMBOLS[tab].trim().split(" ");
        if (tab != 0 || recentSymbols.isEmpty()) return base;
        java.util.List<String> out = new ArrayList<>(recentSymbols);
        java.util.Set<String> seen = new java.util.HashSet<>(out);
        for (String s : base) {
            if (seen.add(s)) out.add(s);
        }
        return out.toArray(new String[0]);
    }

    /** 常用语：就在键盘这块区域里，点一条直接上屏，长按删掉。 */
    private void buildPhrasePage() {
        List<String> phrases = sortedPhrases();
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setBackgroundColor(cKeyBg);
        head.setPadding(dp(8), 0, dp(4), 0);
        TextView label = new TextView(this);
        label.setText("常用语 " + phrases.size() + "/" + PHRASE_LIMIT + " · 按使用次数排序");
        label.setTextColor(cAccent);
        label.setTextSize(12);
        label.setLayoutParams(new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        head.addView(label);
        TextView grab = new TextView(this);
        grab.setText("＋存当前");
        grab.setTextColor(cAccent);
        grab.setTextSize(13);
        grab.setPadding(dp(8), dp(7), dp(8), dp(7));
        grab.setOnClickListener(v -> captureFromInput());
        head.addView(grab);
        TextView clear = new TextView(this);
        clear.setText("清空");
        clear.setTextColor(cText);
        clear.setTextSize(13);
        clear.setPadding(dp(6), dp(7), dp(8), dp(7));
        clear.setOnClickListener(v -> {
            savePhrases(new ArrayList<>());
            buildKeyboard();
            updateCandidates();
        });
        head.addView(clear);
        keyboardArea.addView(head, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(32)));

        ScrollView sv = new ScrollView(this);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        if (phrases.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("还没有常用语。\n同一段话打满 3 次会自动收进来，\n按使用次数排序、最多留 200 条；\n也可以先在输入框里打好，再点右上角「＋存当前」。");
            empty.setTextColor(cText);
            empty.setTextSize(13);
            empty.setPadding(dp(12), dp(10), dp(12), dp(10));
            list.addView(empty);
        } else {
            int perRow = 2;
            LinearLayout row = null;
            for (int i = 0; i < phrases.size(); i++) {
                if (i % perRow == 0) {
                    row = new LinearLayout(this);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setPadding(sidePad(), 0, sidePad(), 0);
                    list.addView(row, new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT, dp(keyHeight)));
                }
                final String p = phrases.get(i);
                TextView b = key(p.length() > 8 ? p.substring(0, 8) + "…" : p, null, tv ? 6 : 2,
                        v -> commitPlain(p));
                b.setTextSize(14);
                b.setOnLongClickListener(v -> {
                    removePhrase(p);
                    Toast.makeText(this, "已删除这条常用语", Toast.LENGTH_SHORT).show();
                    buildKeyboard();
                    updateCandidates();
                    return true;
                });
                row.addView(b);
                // 遥控器没有长按：电视上直接给一个删除键，不然常用语删不掉
                if (tv) {
                    row.addView(grayKey("×", 1, v -> {
                        removePhrase(p);
                        Toast.makeText(this, "已删除这条常用语", Toast.LENGTH_SHORT).show();
                        buildKeyboard();
                        updateCandidates();
                    }));
                }
            }
            if (row != null && phrases.size() % perRow != 0) row.addView(spacer(tv ? 7 : 2));
        }
        sv.addView(list);
        keyboardArea.addView(sv, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(keyHeight * 3)));

        LinearLayout bottom = newRow();
        bottom.addView(grayKey("返回键盘", 4, v -> closeToKeyboard()));
        bottom.addView(grayKey("收起", 2, v -> requestHideSelf(0)));
    }

    /** 把输入框里刚打的一段文字直接收成常用语（地址、邮箱这类最实用）。 */
    private void captureFromInput() {
        String s = "";
        InputConnection ic = getCurrentInputConnection();
        if (ic != null) {
            CharSequence cs = ic.getTextBeforeCursor(60, 0);
            if (cs != null) s = cs.toString();
        }
        s = s.replace('\n', ' ').trim();
        if (s.length() < 2) {
            Toast.makeText(this, "先在输入框里打几个字，再点「＋存当前」", Toast.LENGTH_SHORT).show();
            return;
        }
        if (s.length() > 60) s = s.substring(s.length() - 60).trim();
        addPhrase(s);
        Toast.makeText(this, "已存入常用语", Toast.LENGTH_SHORT).show();
        buildKeyboard();
        updateCandidates();
    }

    /** 常用语按使用次数降序，次数一样的保持加入顺序。 */
    private List<String> sortedPhrases() {
        List<String> list = loadPhrases();
        list.sort((a, b) -> Integer.compare(
                phraseCounts.getOrDefault(b, 1), phraseCounts.getOrDefault(a, 1)));
        return list;
    }

    private List<String> loadPhrases() {
        List<String> out = new ArrayList<>();
        String raw = prefs.getString(KEY_PHRASES, "");
        for (String line : raw.split("\n")) {
            String s = line.trim();
            if (!s.isEmpty()) out.add(s);
        }
        return out;
    }

    private void savePhrases(List<String> list) {
        StringBuilder sb = new StringBuilder();
        for (String s : list) {
            if (s == null || s.trim().isEmpty()) continue;
            if (sb.length() > 0) sb.append('\n');
            sb.append(s.trim());
        }
        prefs.edit().putString(KEY_PHRASES, sb.toString()).apply();
    }

    private void addPhrase(String s) {
        if (s == null || s.trim().isEmpty()) return;
        String v = s.trim();
        if (!phraseCounts.containsKey(v)) phraseCounts.put(v, 1);
        List<String> list = loadPhrases();
        list.remove(v);
        list.add(0, v);
        while (list.size() > PHRASE_LIMIT) list.remove(list.size() - 1);
        savePhrases(list);
    }

    private void removePhrase(String s) {
        List<String> list = loadPhrases();
        list.remove(s);
        savePhrases(list);
    }

    // ---------------- 常用语自动学习 ----------------

    /**
     * 常用语学习：每次上屏都按「这一段文字」计数，同一段打满 3 次就收进来。
     * 只统计 2–20 个字、含中文/邮箱/长数字的片段，标点和单字不占位。
     */
    private void learnCommit(String text) {
        if (text == null) return;
        String s = text.replace('\n', ' ').trim();
        if (s.length() < 3 || s.length() > 20) return;
        if (!worthSaving(s)) return;
        int n = phraseCounts.containsKey(s) ? phraseCounts.get(s) : 0;
        n++;
        phraseCounts.put(s, n);
        savePhraseCounts();
        if (n < LEARN_MIN_COUNT) return;
        if (loadPhrases().contains(s)) return;
        addPhrase(s);
        Toast.makeText(this, "常用语已收录：" + s, Toast.LENGTH_SHORT).show();
    }

    // ---------------- 组词：拼音逐字上屏 → 收进用户词库 ----------------

    /**
     * 拼音里整词候选里没有（比如「优化师」），用户会先选「优」、再选「化」、再选「师」。
     * 这里把连续上屏的单字攒起来（间隔 5 秒内、中间没空格/标点/字母），
     * 攒到 2–5 个字就按音节拼成编码收进用户词库，下次打全拼或简拼能整词出来。
     */
    private void learnNewWord(String text, String rawCode) {
        // 拼音、双拼、九键、笔画、五笔都是逐字上屏的，都能攒成词；
        // 原来只认拼音，笔画打「高」「跟」「鞋」三遍也学不会，联想自然出不来。
        boolean charMode = "pinyin".equals(mode) || "shuangpin".equals(mode)
                || "pinyin9".equals(mode) || "stroke".equals(mode) || "wubi".equals(mode);
        // 词库还没装好时 hasWord() 一律为 false，会把「你好」这种词库自带的词当新词收进用户词库。
        // 这段窗口只有零点几秒，宁可这期间不学词。
        if (!dictReady) {
            clearWordLearn();
            return;
        }
        if (!charMode || !isChineseWord(text) || text.length() != 1) {
            // 选了整词、打了空格标点、切了模式：这轮组词到此为止
            clearWordLearn();
            return;
        }
        long now = SystemClock.elapsedRealtime();
        if (now - wordLearnAt > WORD_LEARN_GAP) clearWordLearn();
        wordLearnAt = now;

        String syl = syllableOf(text, rawCode);
        if (syl == null) {
            clearWordLearn();
            return;
        }
        wordLearnChars.append(text);
        if (wordLearnCode.length() > 0) wordLearnCode.append(' ');
        wordLearnCode.append(syl);
        // 只留最近 5 个字（成语封顶），再长就是整句了
        while (wordLearnChars.length() > 5) {
            wordLearnChars.deleteCharAt(0);
            String codes = wordLearnCode.toString();
            int sp = codes.indexOf(' ');
            wordLearnCode.setLength(0);
            if (sp >= 0 && sp + 1 < codes.length()) wordLearnCode.append(codes.substring(sp + 1));
        }
        if (wordLearnChars.length() < 2) return;

        String word = wordLearnChars.toString();
        if (dict.hasWord(word)) {
            // 词库里本来就有：不重复收录，但要记一笔「这两个字/三个字是一起打的」，
            // 联想和候选排序都靠这个次数往前顶。
            bumpFreq(word, -1);
            return;
        }
        rememberWord(word, wordLearnCode.toString());
    }

    /** 取这个字这次用的拼音：优先用刚打的那串编码，拿不到就按字反查。 */
    private String syllableOf(String ch, String rawCode) {
        String raw = rawCode == null ? "" : rawCode;
        String full = null;
        if ("pinyin".equals(mode) && isAsciiLetters(raw)) {
            // 全拼直接用；单字母只有 a/e/o 才算音节，其余是简拼，交给反查。
            // 超过 6 个字母说明打的是整句拼音（youhuashi），不是这个字的读音
            if (raw.length() <= 6 && (raw.length() >= 2 || "aeo".contains(raw))) full = raw;
        } else if ("shuangpin".equals(mode) && isAsciiLetters(raw)) {
            String p = ShuangPin.toPinyin(raw);
            if (p != null && isAsciiLetters(p) && p.length() <= 6) full = p;
        }
        if (full == null) full = dict.charPinyin(ch.charAt(0));
        return full;
    }

    private static boolean isAsciiLetters(String s) {
        if (s.isEmpty()) return false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < 'a' || c > 'z') return false;
        }
        return true;
    }

    private void clearWordLearn() {
        wordLearnChars.setLength(0);
        wordLearnCode.setLength(0);
        wordLearnAt = 0;
    }

    /** 收进用户词库：立刻写进内存词库（本次输入就能用），同时落盘。 */
    private void rememberWord(String word, String code) {
        if (word.isEmpty() || code.isEmpty()) return;
        if (userWords.containsKey(word)) return;
        userWords.put(word, code);
        while (userWords.size() > USER_WORDS_MAX) {
            java.util.Iterator<String> it = userWords.keySet().iterator();
            if (!it.hasNext()) break;
            it.next();
            it.remove();
        }
        // 权重给高一点：下次打全拼/简拼能排进前几位。
        // 这里不再担心「垃圾词霸占首位」——用户是自己一个字一个字选出来的，
        // 而且新排序模型里它只算打过一次，后面真正常用的词自然会把它挤下去。
        dict.addWord(word, code, 8000);
        // 记一次使用：联想和候选排序都靠它，刚组的词下次就能排前面
        bumpFreq(word, -1);
        saveUserWords();
        // 一句话里逐字打会连续造好几个词，Toast 限流，8 秒最多一条
        long now = SystemClock.elapsedRealtime();
        if (now - learnToastAt > 2500) {
            learnToastAt = now;
            Toast.makeText(this, "已组词并记住：" + word, Toast.LENGTH_SHORT).show();
        }
    }

    private void loadUserWords() {
        userWords.clear();
        String raw = prefs.getString(USER_WORDS_KEY, "");
        if (raw.isEmpty()) return;
        for (String line : raw.split("\n")) {
            if (line.isEmpty()) continue;
            int t = line.indexOf('\t');
            if (t <= 0 || t + 1 >= line.length()) continue;
            String code = line.substring(0, t);
            String word = line.substring(t + 1);
            userWords.put(word, code);
            dict.addWord(word, code, 8000);
        }
    }

    private void saveUserWords() {
        StringBuilder sb = new StringBuilder();
        for (java.util.Map.Entry<String, String> e : userWords.entrySet()) {
            sb.append(e.getValue()).append('\t').append(e.getKey()).append('\n');
        }
        prefs.edit().putString(USER_WORDS_KEY, sb.toString()).apply();
    }

    /** 值得收藏的：一句中文，或者像邮箱/地址/号码这种带 @ 和长数字的。 */
    private boolean worthSaving(String s) {
        int han = 0;
        int digit = 0;
        boolean at = false;
        for (char c : s.toCharArray()) {
            if (c >= '\u4e00' && c <= '\u9fff') han++;
            else if (c >= '0' && c <= '9') digit++;
            else if (c == '@') at = true;
        }
        return han >= 2 || at || digit >= 6;
    }

    private void loadPhraseCounts() {
        phraseCounts.clear();
        String raw = prefs.getString(LEARN_KEY, "");
        if (raw.isEmpty()) return;
        try {
            JSONObject obj = new JSONObject(raw);
            java.util.Iterator<String> it = obj.keys();
            while (it.hasNext()) {
                String k = it.next();
                phraseCounts.put(k, obj.getInt(k));
            }
        } catch (JSONException ignored) {
        }
    }

    private void savePhraseCounts() {
        JSONObject obj = new JSONObject();
        for (java.util.Map.Entry<String, Integer> e : phraseCounts.entrySet()) {
            try {
                obj.put(e.getKey(), e.getValue());
            } catch (JSONException ignored) {
            }
        }
        prefs.edit().putString(LEARN_KEY, obj.toString()).apply();
    }

    /** 皮肤：内置 8 套简约皮肤 + 导入的搜狗皮肤，点一下立即生效；最后一格是导入入口。 */
    private void buildSkinPage() {
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);

        final int perRow = 5;
        final int total = skins.size() + 1;   // 最后一格放「导入皮肤」
        LinearLayout row = null;
        for (int i = 0; i < total; i++) {
            if (i % perRow == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setPadding(dp(4), dp(2), dp(4), dp(2));
                grid.addView(row, new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, dp(keyHeight * 3 / 2)));
            }
            if (i == skins.size()) {
                row.addView(importSkinTile());
            } else {
                Skin s = skins.get(i);
                row.addView(skinTile(i, s.id.equals(skinId)));
            }
        }
        if (row != null) {
            for (int i = total; i % perRow != 0; i++) row.addView(blankTile());
        }
        sv.addView(grid, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        keyboardArea.addView(sv, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(keyHeight * 3)));

        LinearLayout bottom = newRow();
        bottom.addView(grayKey("返回键盘", 4, v -> closeToKeyboard()));
        bottom.addView(grayKey("收起", 2, v -> requestHideSelf(0)));
    }

    private View skinTile(int idx, boolean active) {
        final Skin s = skins.get(idx);
        String[] c = s.colors();
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        GradientDrawable g = new GradientDrawable();
        g.setColor(Color.parseColor(c[1]));
        g.setCornerRadius(dp(10));
        g.setStroke(dp(active ? 2 : 1), active ? cAccent : cStroke);
        box.setBackground(g);
        // 三块小色卡，一眼看出这套皮肤的配色
        LinearLayout swatch = new LinearLayout(this);
        swatch.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < 3; i++) {
            View v = new View(this);
            GradientDrawable d = new GradientDrawable();
            d.setColor(Color.parseColor(c[i]));
            d.setCornerRadius(dp(4));
            v.setBackground(d);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(14), dp(14));
            lp.setMargins(dp(2), 0, dp(2), 0);
            v.setLayoutParams(lp);
            swatch.addView(v);
        }
        box.addView(swatch);
        TextView tv = new TextView(this);
        // 去掉导入前缀再截断；文字颜色跟着格子自己的底色走，深色主题下浅色格子也能看清
        String disp = s.name.startsWith("[导入] ") ? s.name.substring(5) : s.name;
        disp = disp.length() > 6 ? disp.substring(0, 6) : disp;
        tv.setText(disp + (active ? " · 当前" : ""));
        tv.setTextSize(10);
        int tileText = android.graphics.Color.luminance(Color.parseColor(c[1])) > 0.5f
                ? Color.parseColor("#1A1A1A") : Color.parseColor("#F2F2F7");
        tv.setTextColor(tileText);
        tv.setGravity(Gravity.CENTER);
        tv.setSingleLine(true);
        tv.setPadding(dp(2), dp(5), dp(2), 0);
        box.addView(tv);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.MATCH_PARENT, 1);
        lp.setMargins(dp(3), dp(3), dp(3), dp(3));
        box.setLayoutParams(lp);
        box.setOnClickListener(v -> {
            skinId = s.id;
            prefs.edit().putString(KEY_SKIN_ID, skinId).apply();
            applySkin();
            refreshChromeColors();
            buildKeyboard();
            updateCandidates();
        });
        if (s.custom) {
            // 导入的皮肤：长按删除，内置皮肤不响应长按
            box.setOnLongClickListener(v -> {
                SkinStore.deleteCustom(this, s.id);
                if (s.id.equals(skinId)) skinId = "";
                loadSkins();
                buildKeyboard();
                updateCandidates();
                Toast.makeText(this, "已删除：" + s.name, Toast.LENGTH_SHORT).show();
                return true;
            });
        }
        return box;
    }

    /** 皮肤页最后一格：导入搜狗皮肤包（.ssf / .zip）。 */
    private View importSkinTile() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        GradientDrawable g = new GradientDrawable();
        g.setColor(cGrayBg);
        g.setCornerRadius(dp(10));
        g.setStroke(dp(1), cStroke);
        box.setBackground(g);

        TextView plus = new TextView(this);
        plus.setText("＋");
        plus.setTextSize(17);
        plus.setTextColor(cAccent);
        plus.setGravity(Gravity.CENTER);
        box.addView(plus);
        TextView tv = new TextView(this);
        tv.setText("导入皮肤");
        tv.setTextSize(10);
        tv.setTextColor(cText);
        tv.setGravity(Gravity.CENTER);
        tv.setSingleLine(true);
        tv.setPadding(0, dp(4), 0, 0);
        box.addView(tv);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.MATCH_PARENT, 1);
        lp.setMargins(dp(3), dp(3), dp(3), dp(3));
        box.setLayoutParams(lp);
        box.setOnClickListener(v -> openSettingsForSkin());
        return box;
    }

    private void openSettingsForSkin() {
        Intent i = new Intent(this, SettingsActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        i.putExtra("import_skin", true);
        startActivity(i);
    }


    private void refreshChromeColors() {
        if (rootView != null) rootView.setBackgroundColor(Color.TRANSPARENT);
        applyPanelBg();
        if (codeStrip != null) codeStrip.setBackgroundColor(Color.TRANSPARENT);
        if (toolbarBar != null) toolbarBar.setBackgroundColor(cKeyBg);
        if (candidateBarWrap != null) candidateBarWrap.setBackgroundColor(Color.TRANSPARENT);
        if (candidateBarView != null) candidateBarView.setBackgroundColor(Color.TRANSPARENT);
        if (titleBar != null) titleBar.setBackgroundColor(cKeyBg);
        if (composingView != null) applyingChipBg();
        if (titleView != null) titleView.setTextColor(cText);
    }

    /** 主题布局：键盘高度三档。 */
    private void buildLayoutPage() {
        int rowH = keyHeight * 3 / 2;
        LinearLayout row = panelRow(rowH);
        for (int i = 0; i < HEIGHT_VALUES.length; i++) {
            final int idx = i;
            row.addView(tile(idx == 0 ? "▁" : (idx == 1 ? "▄" : "█"),
                    HEIGHT_NAMES[i], HEIGHT_VALUES[i] * heightBoost / 100 == keyHeight, v -> {
                        keyHeight = HEIGHT_VALUES[idx];
                        prefs.edit().putInt(KEY_HEIGHT, keyHeight).apply();
                        // 电视上存的是标准值，实际高度按电视档位放大
                        keyHeight = keyHeight * heightBoost / 100;
                        buildKeyboard();
                        updateCandidates();
                    }));
        }
        for (int i = HEIGHT_VALUES.length; i < 5; i++) row.addView(blankTile());
        LinearLayout row2 = panelRow(keyHeight * 3 / 2);
        TextView tip = new TextView(this);
        tip.setText("点一下立即生效；键盘高度会记住。\n候选栏、工具栏高度不随此设置变化。");
        tip.setTextSize(12);
        tip.setTextColor(cText);
        tip.setPadding(dp(12), dp(8), dp(12), dp(8));
        row2.addView(tip);
        LinearLayout bottom = newRow();
        bottom.addView(grayKey("返回键盘", 4, v -> closeToKeyboard()));
        bottom.addView(grayKey("收起", 2, v -> requestHideSelf(0)));
    }

    /** 关于：版本号从安装包实时读取，不会和实际版本脱节。 */
    private void buildAboutPage() {
        ScrollView sv = new ScrollView(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundColor(cKeyBg);
        box.setPadding(dp(16), dp(12), dp(16), dp(12));
        TextView name = new TextView(this);
        name.setText("我的输入法");
        name.setTextSize(18);
        name.setTextColor(cText);
        box.addView(name);
        box.addView(aboutLine("版本", versionText()));
        box.addView(aboutLine("包名", getPackageName()));
        box.addView(aboutLine("默认方案", "stroke".equals(mode) ? "笔画输入" : "拼音输入"));
        box.addView(aboutLine("快捷键", "一=h 丨=s 丿=p 丶=n 乙=z，? 为任意笔画"));
        box.addView(aboutLine("词库", "拼音 + 笔画双表，内置常用词与聊天高频字"));
        TextView note = new TextView(this);
        note.setText("本地编译 · 自用版，不含任何联网上传逻辑。");
        note.setTextSize(12);
        note.setTextColor(cText);
        note.setPadding(0, dp(8), 0, 0);
        box.addView(note);
        sv.addView(box);
        keyboardArea.addView(sv, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(keyHeight * 3)));
        LinearLayout bottom = newRow();
        bottom.addView(grayKey("返回键盘", 4, v -> closeToKeyboard()));
        bottom.addView(grayKey("设置页", 3, v -> openSettings()));
    }

    private TextView aboutLine(String k, String v) {
        TextView tv = new TextView(this);
        tv.setText(k + "：" + v);
        tv.setTextSize(13);
        tv.setTextColor(cText);
        tv.setPadding(0, dp(4), 0, 0);
        return tv;
    }

    /** 真实版本号：直接读安装包，装上什么版本就显示什么版本。 */
    private String versionText() {
        try {
            android.content.pm.PackageInfo pi = getPackageManager()
                    .getPackageInfo(getPackageName(), 0);
            return "v" + pi.versionName + "（" + pi.versionCode + "）";
        } catch (PackageManager.NameNotFoundException e) {
            return "未知";
        }
    }

    // ---------------- 语音输入 ----------------

    private void startVoice() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            page = PAGE_VOICE;
            voiceStatus = "还没有麦克风权限";
            voicePartial = "";
            buildKeyboard();
            updateCandidates();
            Toast.makeText(this, "请先授予麦克风权限", Toast.LENGTH_SHORT).show();
            openSettingsForMic();
            return;
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            page = PAGE_VOICE;
            voiceStatus = "本机没有可用的语音识别服务\n可在系统设置里安装「Google 语音服务」后再试";
            voicePartial = "";
            buildKeyboard();
            updateCandidates();
            return;
        }
        page = PAGE_VOICE;
        voiceStatus = "正在聆听…";
        voicePartial = "";
        buildKeyboard();
        updateCandidates();
        startListening();
    }

    private void startListening() {
        stopVoice();
        try {
            sr = SpeechRecognizer.createSpeechRecognizer(this);
            sr.setRecognitionListener(new RecognitionListener() {
                @Override public void onReadyForSpeech(Bundle params) {
                    voiceStatus = "请开始说话…";
                    refreshVoiceView();
                }
                @Override public void onBeginningOfSpeech() {
                    voiceStatus = "正在听…";
                    refreshVoiceView();
                }
                @Override public void onRmsChanged(float rmsdB) { }
                @Override public void onBufferReceived(byte[] buffer) { }
                @Override public void onEndOfSpeech() {
                    voiceStatus = "识别中…";
                    refreshVoiceView();
                }
                @Override public void onError(int error) {
                    listening = false;
                    voiceStatus = "识别失败：" + errorText(error);
                    voicePartial = "";
                    refreshVoiceView();
                }
                @Override public void onResults(Bundle results) {
                    listening = false;
                    ArrayList<String> list =
                            results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    String text = (list != null && !list.isEmpty()) ? list.get(0).trim() : "";
                    if (!text.isEmpty()) {
                        page = PAGE_KEY;
                        voiceStatus = "";
                        voicePartial = "";
                        buildKeyboard();
                        commitPlain(text);
                    } else {
                        voiceStatus = "没听清，再说一次";
                        refreshVoiceView();
                    }
                }
                @Override public void onPartialResults(Bundle partialResults) {
                    ArrayList<String> list = partialResults
                            .getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    if (list != null && !list.isEmpty()) {
                        voicePartial = list.get(0);
                        refreshVoiceView();
                    }
                }
                @Override public void onEvent(int eventType, Bundle params) { }
            });
            Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN");
            i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
            i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3);
            sr.startListening(i);
            listening = true;
        } catch (Throwable t) {
            voiceStatus = "启动语音识别失败：" + t;
            refreshVoiceView();
        }
    }

    private void stopVoice() {
        listening = false;
        if (sr != null) {
            try {
                sr.stopListening();
                sr.cancel();
                sr.destroy();
            } catch (Throwable ignored) {
            }
            sr = null;
        }
    }

    private void refreshVoiceView() {
        if (voiceStatusView == null) return;
        String text = voiceStatus;
        if (!voicePartial.isEmpty()) text = text + "\n" + voicePartial;
        voiceStatusView.setText(text);
    }

    private String errorText(int error) {
        switch (error) {
            case SpeechRecognizer.ERROR_NETWORK_TIMEOUT: return "网络超时";
            case SpeechRecognizer.ERROR_NETWORK: return "网络错误";
            case SpeechRecognizer.ERROR_AUDIO: return "录音出错";
            case SpeechRecognizer.ERROR_SERVER: return "服务端出错";
            case SpeechRecognizer.ERROR_CLIENT: return "客户端出错";
            case SpeechRecognizer.ERROR_SPEECH_TIMEOUT: return "没听到声音";
            case SpeechRecognizer.ERROR_NO_MATCH: return "没听清";
            case SpeechRecognizer.ERROR_RECOGNIZER_BUSY: return "识别器忙，稍后再试";
            case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS: return "缺少麦克风权限";
            default: return "错误码 " + error;
        }
    }

    private void buildVoicePage() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setBackgroundColor(cKeyBg);
        keyboardArea.addView(box, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(keyHeight * 3)));
        TextView ic = new TextView(this);
        ic.setText(listening ? "🎤" : "🎙️");
        ic.setTextSize(34);
        ic.setGravity(Gravity.CENTER);
        box.addView(ic);
        voiceStatusView = new TextView(this);
        voiceStatusView.setTextSize(15);
        voiceStatusView.setTextColor(cText);
        voiceStatusView.setGravity(Gravity.CENTER);
        voiceStatusView.setPadding(dp(18), dp(6), dp(18), 0);
        box.addView(voiceStatusView);
        refreshVoiceView();

        LinearLayout bottom = newRow();
        bottom.addView(grayKey("取消", 2, v -> {
            stopVoice();
            voiceStatus = "";
            voicePartial = "";
            closeToKeyboard();
        }));
        bottom.addView(blueKey(listening ? "重新说" : "开始说话", 4, v -> {
            voiceStatus = "正在聆听…";
            voicePartial = "";
            buildKeyboard();
            updateCandidates();
            startListening();
        }));
        bottom.addView(grayKey("收起", 2, v -> {
            stopVoice();
            requestHideSelf(0);
        }));
    }

    // ---------------- 键盘绘制 ----------------

    private void buildKeyboard() {
        keyboardArea.removeAllViews();
        switch (page) {
            case PAGE_SYMBOL: buildSymbolKeyboard(); break;
            case PAGE_NUM: buildNumberPad(); break;
            case PAGE_MORE: buildMorePage(); break;
            case PAGE_CLIP: buildClipboardKeyboard(); break;
            case PAGE_PANEL: buildPanelPage(); break;
            case PAGE_IME: buildImePanelPage(); break;
            case PAGE_EMOJI: buildEmojiPage(); break;
            case PAGE_PHRASE: buildPhrasePage(); break;
            case PAGE_SKIN: buildSkinPage(); break;
            case PAGE_LAYOUT: buildLayoutPage(); break;
            case PAGE_VOICE: buildVoicePage(); break;
            case PAGE_ABOUT: buildAboutPage(); break;
            default:
                if (english) buildEnglishKeyboard();
                else if ("stroke".equals(mode)) buildStrokeKeyboard();
                else if ("wubi".equals(mode)) buildWubiKeyboard();
                else if ("pinyin9".equals(mode)) buildT9Keyboard();
                else buildPinyinKeyboard();
        }
    }

    private void buildStrokeKeyboard() {
        // 对齐搜狗笔画键盘：4 行 × 5 列（左标点 / 中间数字笔画 / 右功能）
        LinearLayout row1 = newRow();
        row1.addView(grayKey("，", 2, v -> commit("，")));
        row1.addView(numKey("1", "一", "h"));
        row1.addView(numKey("2", "丨", "s"));
        row1.addView(numKey("3", "丿", "p"));
        row1.addView(backspaceKey(2));

        LinearLayout row2 = newRow();
        row2.addView(grayKey("?", 2, v -> commit("?")));
        row2.addView(numKey("4", "丶", "n"));
        row2.addView(numKey("5", "∠", "z"));
        row2.addView(numKey("6", "通配", "?"));
        row2.addView(grayKey("换行", 2, v -> enter()));

        LinearLayout row3 = newRow();
        row3.addView(grayKey("。", 2, v -> commit("。")));
        TextView fenci = numKey("7", "分词", null);
        fenci.setOnClickListener(v -> splitWord());
        row3.addView(fenci);
        TextView colon = numKey("8", "：", null);
        colon.setOnClickListener(v -> commit("："));
        row3.addView(colon);
        TextView semi = numKey("9", "；", null);
        semi.setOnClickListener(v -> commit("；"));
        row3.addView(semi);
        row3.addView(grayKey("0", 2, v -> commit("0")));

        LinearLayout row4 = newRow();
        row4.addView(grayKey("符", 2, v -> openSymbols()));
        row4.addView(grayKey("123", 3, v -> openNumberPad()));
        row4.addView(grayKey("空格", 3, v -> commit(" ")));
        row4.addView(grayKey("中/英", 3, v -> toggleEnglish()));
        row4.addView(blueKey("搜索", 2, v -> enter()));
    }

    /** 五笔 86：25 字母键 + z 万能键，编码直接查 wubi_words.tsv 的前缀。 */
    private void buildWubiKeyboard() {
        String[] rows = {"qwertyuiop", "asdfghjkl", "zxcvbnm"};
        LinearLayout row1 = newRow();
        for (char c : rows[0].toCharArray()) {
            String ch = String.valueOf(c);
            row1.addView(key(ch, ch, 2, null));
        }
        LinearLayout row2 = newRow();
        for (char c : rows[1].toCharArray()) {
            String ch = String.valueOf(c);
            row2.addView(key(ch, ch, 2, null));
        }
        row2.addView(backspaceKey(2));
        LinearLayout row3 = newRow();
        row3.addView(grayKey("符", 3, v -> openSymbols()));
        for (char c : rows[2].toCharArray()) {
            String ch = String.valueOf(c);
            row3.addView(key(ch, ch, 2, null));
        }
        row3.addView(grayKey("分词", 3, v -> splitWord()));
        LinearLayout row4 = newRow();
        row4.addView(grayKey("中/英", 3, v -> toggleEnglish()));
        row4.addView(grayKey("空格", 9, v -> commitFirstOrSpace()));
        row4.addView(grayKey("，", 2, v -> commit("，")));
        row4.addView(grayKey("。", 2, v -> commit("。")));
        row4.addView(blueKey("搜索", 4, v -> enter()));
    }

    /** 拼音九键：2–9 对应字母组，0 上屏空格；编码是数字串，按全拼的九宫格编码前缀匹配。 */
    private void buildT9Keyboard() {
        String[][] keys = {{"2", "abc"}, {"3", "def"}, {"4", "ghi"},
                {"5", "jkl"}, {"6", "mno"}, {"7", "pqrs"},
                {"8", "tuv"}, {"9", "wxyz"}};
        for (int r = 0; r < 3; r++) {
            LinearLayout row = newRow();
            row.addView(spacer(1));
            for (int c = 0; c < 3; c++) {
                // 九键只有 2–9 共 8 个数字键，3×3 的第 9 格补一个「分词」，别让下标越界
                int idx = r * 3 + c;
                if (idx < keys.length) {
                    String[] k = keys[idx];
                    row.addView(t9Key(k[0], k[1]));
                } else {
                    TextView split = grayKey("分词", 6, v -> splitWord());
                    LinearLayout.LayoutParams lp =
                            (LinearLayout.LayoutParams) split.getLayoutParams();
                    lp.setMargins(dp(tv ? 12 : 7), dp(tv ? 4 : 2),
                            dp(tv ? 12 : 7), dp(tv ? 4 : 2));
                    split.setLayoutParams(lp);
                    row.addView(split);
                }
            }
            row.addView(spacer(1));
        }
        LinearLayout row4 = newRow();
        row4.addView(grayKey("符", 4, v -> openSymbols()));
        row4.addView(backspaceKey(4));
        row4.addView(t9SpaceKey(4));
        row4.addView(grayKey("中/英", 4, v -> toggleEnglish()));
        row4.addView(blueKey("搜索", 4, v -> enter()));
    }

    /**
     * 九键字母键：键面只写字母（ABC / DEF），不再压一个大数字。
     * 拼音九键按的是字母，数字只是内部编码，显示出来只会误导；想直接上屏数字就长按。
     */
    private TextView t9Key(String digits, String letters) {
        TextView b = key(letters.toUpperCase(), null, 6, null);
        b.setOnClickListener(v -> onInput(digits));
        b.setOnLongClickListener(v -> {
            commit(digits);
            return true;
        });
        b.setTextSize(19);
        // 九宫格：三列撑满整行（跟第一行等宽），列间留白比普通键稍大一点，看着不糊成一片
        // —— 只对电视版生效，手机版保持原来的紧凑间距
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) b.getLayoutParams();
        if (tv) lp.setMargins(dp(12), dp(4), dp(12), dp(4));
        b.setLayoutParams(lp);
        return b;
    }

    /** 九键的 0：短按上屏空格，长按出 0。 */
    private TextView t9SpaceKey(int weight) {
        TextView b = grayKey("空格", weight, v -> commitFirstOrSpace());
        b.setText("0\n空格");
        b.setTextSize(16);
        b.setOnLongClickListener(v -> {
            commit("0");
            return true;
        });
        return b;
    }

    /** 搜狗 26 键拼音布局：10 / 9 居中 / 123+7+退格 / 功能行，统一 20 份宽度。 */
    private void buildPinyinKeyboard() {
        String[] rows = {"qwertyuiop", "asdfghjkl", "zxcvbnm"};
        LinearLayout row1 = newRow();
        for (char c : rows[0].toCharArray()) {
            row1.addView(key(upper(c), String.valueOf(c), 2, null));
        }
        LinearLayout row2 = newRow();
        row2.addView(spacer(1));
        for (char c : rows[1].toCharArray()) {
            row2.addView(key(upper(c), String.valueOf(c), 2, null));
        }
        row2.addView(spacer(1));
        LinearLayout row3 = newRow();
        row3.addView(key("123", null, 3, v -> openNumberPad()));
        for (char c : rows[2].toCharArray()) {
            row3.addView(key(upper(c), String.valueOf(c), 2, null));
        }
        row3.addView(backspaceKey(3));
        LinearLayout row4 = newRow();
        row4.addView(grayKey("符号", 3, v -> openSymbols()));
        row4.addView(key("中/英", null, 3, v -> toggleEnglish()));
        row4.addView(key("空格", null, 8, v -> commit(" ")));
        row4.addView(key("，", null, 3, v -> commit("，")));
        row4.addView(blueKey("搜索", 3, v -> enter()));
    }

    /** 「中/英」：切成 26 键英文键盘，按键直接上屏字母；第三行左端是「大写 / 小写」切换。 */
    private void buildEnglishKeyboard() {
        String[] rows = {"qwertyuiop", "asdfghjkl", "zxcvbnm"};
        LinearLayout row1 = newRow();
        for (char c : rows[0].toCharArray()) {
            final String ch = String.valueOf(enUpper ? Character.toUpperCase(c) : c);
            row1.addView(key(ch, null, 2, v -> commit(ch)));
        }
        LinearLayout row2 = newRow();
        row2.addView(spacer(1));
        for (char c : rows[1].toCharArray()) {
            final String ch = String.valueOf(enUpper ? Character.toUpperCase(c) : c);
            row2.addView(key(ch, null, 2, v -> commit(ch)));
        }
        row2.addView(spacer(1));
        LinearLayout row3 = newRow();
        // 这一格原来是「123」，英文输入用不上数字页，改成大小写切换；长按仍可唤出数字页
        TextView caps = enUpper
                ? blueKey("shift", 3, v -> toggleEnCase())
                : grayKey("Shift", 3, v -> toggleEnCase());
        caps.setOnLongClickListener(v -> {
            openNumberPad();
            return true;
        });
        row3.addView(caps);
        for (char c : rows[2].toCharArray()) {
            final String ch = String.valueOf(enUpper ? Character.toUpperCase(c) : c);
            row3.addView(key(ch, null, 2, v -> commit(ch)));
        }
        row3.addView(backspaceKey(3));
        LinearLayout row4 = newRow();
        row4.addView(grayKey("?123", 3, v -> openSymbols()));
        row4.addView(key("中文", null, 3, v -> toggleEnglish()));
        row4.addView(key("space", null, 8, v -> commit(" ")));
        row4.addView(key(".", null, 3, v -> commit(".")));
        row4.addView(blueKey("Go", 3, v -> enter()));
    }

    /** 英文大小写切换：切完立刻重绘键盘，字母键跟着变。 */
    private void toggleEnCase() {
        enUpper = !enUpper;
        buildKeyboard();
    }

    /**
     * 数字键盘：4 行 × 5 列，完全照笔画键盘的格子来。
     *
     * 左列标点、右列功能键各占 2，中间三列数字占 3（第 4 行为了 0 和上面的 8 对齐，
     * 中间给 6、两侧给 5，比例正好落在同一列线上），这样每一格都比以前那种
     * 五等分的按钮更宽，跟笔画键一样大、一样好按。
     */
    private void buildNumberPad() {
        String[][] grid = {
                {"，", "1", "2", "3", "⌫"},
                {"。", "4", "5", "6", "换行"},
                {"-", "7", "8", "9", "+"},
                {"返回键盘", ".", "0", "空格", "收起"}
        };
        for (int r = 0; r < grid.length; r++) {
            LinearLayout row = newRow();
            for (int c = 0; c < grid[r].length; c++) {
                String label = grid[r][c];
                boolean digit = label.length() == 1
                        && label.charAt(0) >= '0' && label.charAt(0) <= '9';
                if (digit) {
                    // 第 4 行的 0 居中，权重取 6，跟上面中间那列对齐
                    row.addView(numPadKey(label, r == 3 ? 6 : 3));
                } else {
                    row.addView(grayKey(label, r == 3 ? 5 : 2, padAction(label)));
                }
            }
        }
    }

    /** 数字键盘上的数字键：跟笔画键同宽同高，只是字更大更好点。 */
    private TextView numPadKey(String digit, int weight) {
        TextView b = key(digit, null, weight, v -> commit(digit));
        b.setTextSize(24);
        return b;
    }

    /** 数字键盘的功能键：退格/换行/空格/返回/收起，直接上屏的标点走 commit。 */
    private View.OnClickListener padAction(String label) {
        switch (label) {
            case "⌫": return v -> backspace();
            case "换行": return v -> enter();
            case "空格": return v -> commit(" ");
            case "返回键盘": return v -> closeToKeyboard();
            case "收起": return v -> requestHideSelf(0);
            default: return v -> commit(label);
        }
    }

    /** 更多候选：当前编码的全部候选铺成 4 列网格，点一个上屏并回到键盘。 */
    private void buildMorePage() {
        String rawCode = composing.toString();
        List<Dictionary.Entry> hits;
        if ("pinyin9".equals(mode)) {
            List<String> combos = dict.t9Combos(rawCode);
            String pinyinCode = t9Combo.isEmpty()
                    ? (combos.isEmpty() ? "" : combos.get(0).replace(" ", ""))
                    : t9Combo.replace(" ", "");
            hits = pinyinCode.isEmpty()
                    ? dict.lookup(mode, rawCode, freqModel)
                    : dict.lookup("pinyin", pinyinCode, freqModel);
        } else {
            hits = dict.lookup(mode, queryCode(rawCode), freqModel);
        }
        // 拼音逐字候选也进入完整候选页。
        if ("pinyin".equals(mode) && rawCode.length() >= 2) {
            int cut = selectedPinyinFirstCut(rawCode);
            if (cut > 0 && cut < rawCode.length()) {
                List<Dictionary.Entry> singles = dict.singleChars(rawCode.substring(0, cut), freqModel);
                java.util.HashSet<String> seen = new java.util.HashSet<>();
                List<Dictionary.Entry> merged = new ArrayList<>();
                boolean chaining = wordLearnChars.length() > 0;
                if (chaining) {
                    for (Dictionary.Entry e : singles) if (seen.add(e.word)) merged.add(e);
                }
                for (Dictionary.Entry e : hits) if (seen.add(e.word)) merged.add(e);
                if (!chaining) {
                    for (Dictionary.Entry e : singles) if (seen.add(e.word)) merged.add(e);
                }
                hits = merged;
            }
        }
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(false);
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        LinearLayout row = null;
        for (int i = 0; i < hits.size(); i++) {
            if (i % 4 == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setPadding(sidePad(), 0, sidePad(), 0);
                row.setGravity(Gravity.CENTER_VERTICAL);
                grid.addView(row, new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, dp(keyHeight)));
            }
            final String w = hits.get(i).word;
            final int pos = i;
            TextView b = key(w, null, 1, v -> {
                page = PAGE_KEY;
                buildKeyboard();
                commit(w, 0, pos);
            });
            b.setTextSize(20);
            row.addView(b);
        }
        if (row != null && hits.size() % 4 != 0) {
            for (int i = hits.size() % 4; i < 4; i++) row.addView(spacer(1));
        }
        sv.addView(grid);
        keyboardArea.addView(sv, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(keyHeight * 4)));
    }

    private void splitWord() {
        List<Dictionary.Entry> hits = dict.lookup(mode, queryCode(composing.toString()));
        if (!hits.isEmpty()) commit(hits.get(0).word);
        else {
            composing.setLength(0);
            updateCandidates();
        }
    }

    private void onInput(String code) {
        if ("wubi".equals(mode) && composing.length() >= 4) return;
        if ("pinyin9".equals(mode) && composing.length() >= 16) return;
        associating = false;
        assocBase = "";
        assocSteps = 0;
        composing.append(code);
        // 输入串发生变化后，之前的拼音切分选择不再沿用。
        selectedPinyinSplit = "";
        // 又敲了新数字：拼音组合重来，回到最可能的那个
        t9Combo = "";
        t9ComboIdx = -1;
        updateCandidates();
    }

    /** 五笔、九键下空格上屏首选词（和搜狗一致），没有候选才当空格用。 */
    private void commitFirstOrSpace() {
        if (composing.length() > 0) {
            List<Dictionary.Entry> hits = dict.lookup(mode, queryCode(composing.toString()), freqModel);
            if (!hits.isEmpty()) {
                commit(hits.get(0).word);
                return;
            }
        }
        commit(" ");
    }

    private void backspace() {
        InputConnection ic = getCurrentInputConnection();
        if (associating) {
            associating = false;
            assocBase = "";
            assocSteps = 0;
            updateCandidates();
            return;
        }
        if (composing.length() > 0) {
            composing.deleteCharAt(composing.length() - 1);
            selectedPinyinSplit = "";
            // 删了一位，九键的拼音组合就对不上新的数字串了，回到默认组合
            t9Combo = "";
            t9ComboIdx = -1;
            updateCandidates();
        } else if (ic != null) {
            ic.deleteSurroundingText(1, 0);
            // 回删说明在改错，上一轮组词作废
            clearWordLearn();
        }
    }

    private void commit(String text) {
        commit(text, 0, -1);
    }

    private void commit(String text, int cut) {
        commit(text, cut, -1);
    }

    /**
     * 上屏。cut > 0 表示「逐字选择」：只吃掉前 cut 个字母，剩下的编码留着继续选。
     * pos 是这次从候选栏里点的是第几个（-1 = 不是从候选里点的），用来纠正排序。
     */
    private void commit(String text, int cut, int pos) {
        InputConnection ic = getCurrentInputConnection();
        if (ic != null) ic.commitText(text, 1);
        String codeBefore = composing.toString();
        // 逐字选择：只吃掉这一个音节的编码，剩下的接着选
        String sylCode = codeBefore;
        if (cut > 0 && cut <= composing.length()) {
            sylCode = composing.substring(0, cut);
            composing.delete(0, cut);
        } else {
            composing.setLength(0);
        }
        boolean more = composing.length() > 0;
        associating = false;
        assocBase = "";
        assocChain = "";
        learnCommit(text);
        // 拼音逐字上屏 → 攒成一个词收进用户词库（下次能整词打出来）
        learnNewWord(text, sylCode);
        if (isChineseWord(text)) {
            bumpFreq(text, pos);
            if (more) {
                // 还有编码没选完：直接铺下一音节的候选，不打断
                updateCandidates();
            } else {
                assocChain = text;
                showAssociation(text);
            }
        } else {
            updateCandidates();
        }
    }

    private void commitPlain(String s) {
        InputConnection ic = getCurrentInputConnection();
        if (ic != null) ic.commitText(s, 1);
        composing.setLength(0);
        associating = false;
        assocSteps = 0;
        clearWordLearn();
        updateCandidates();
    }

    private boolean isChineseWord(String s) {
        if (s == null || s.isEmpty()) return false;
        for (char c : s.toCharArray()) {
            if (c < '\u4e00' || c > '\u9fff') return false;
        }
        return true;
    }

    /** 上屏汉字后，候选栏继续给可接续的联想词（如「一」→ 个/些/定/起）。 */
    private void showAssociation(String base) {
        assocSteps = 0;
        // 先看上下文：连着打的几个字比一个字更好猜。笔画输入「高」「跟」之后，
        // 光看「跟」联想不出什么，看「高跟」就能直接给「鞋」。
        List<String> words = new ArrayList<>();
        int ctxLen = Math.min(4, wordLearnChars.length());
        if (ctxLen >= 2) {
            String ctx = wordLearnChars.substring(wordLearnChars.length() - ctxLen);
            words = dict.associate(ctx, freqModel);
        }
        if (words.isEmpty()) words = dict.associate(base, freqModel);
        if (words.isEmpty()) {
            associating = false;
            assocBase = "";
            updateCandidates();
            return;
        }
        renderAssociation(base, words);
    }

    private void renderAssociation(String base, List<String> words) {
        associating = true;
        if (candidateActionBtn != null) {
            candidateActionBtn.setText("X");
            candidateActionBtn.setContentDescription("关闭当前联想词");
        }
        assocBase = base;
        // 联想进度（第几个）只在内部记着，界面上不显示
        showCode(null);
        candidateRow.removeAllViews();
        for (int i = 0; i < words.size(); i++) {
            String w = words.get(i);
            final int pos = i;
            TextView tv = new TextView(this);
            tv.setText(w);
            tv.setTextSize(20);
            tv.setTextColor(cAccent);
            tv.setGravity(Gravity.CENTER_VERTICAL);
            tv.setPadding(dp(11), 0, dp(11), 0);
            tv.setOnClickListener(v -> commitAssociation(w, pos));
            candidateRow.addView(tv, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.MATCH_PARENT));
        }
        if (candidateBarView != null) {
            candidateBarView.post(() -> candidateBarView.scrollTo(0, 0));
        }
        refreshHeader();
    }

    private void commitAssociation(String w, int pos) {
        InputConnection ic = getCurrentInputConnection();
        if (ic != null) ic.commitText(w, 1);
        composing.setLength(0);
        clearWordLearn();
        // 联想上屏也进高频词：片段本身记一次，连起来的那整句也记一次（对齐词库词条）
        bumpFreq(w, pos);
        assocChain = assocChain.isEmpty() ? w : assocChain + w;
        if (assocChain.length() <= 10) bumpFreq(assocChain, pos);
        learnCommit(w);
        assocSteps++;
        if (assocSteps >= ASSOC_MAX) {
            associating = false;
            assocBase = "";
            updateCandidates();
            return;
        }
        // 以刚上屏的词继续联想，这样能一路点下去（一 → 个 → 人 → ...）
        List<String> next = dict.associate(assocChain, freqModel);
        if (next.isEmpty()) next = dict.associate(w, freqModel);
        if (next.isEmpty()) {
            associating = false;
            assocBase = "";
            updateCandidates();
            return;
        }
        renderAssociation(w, next);
    }

    private void enter() {
        InputConnection ic = getCurrentInputConnection();
        if (composing.length() > 0) {
            commit(composing.toString());
        } else if (ic != null) {
            ic.sendKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER));
            ic.sendKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER));
        }
    }

    private String pageTitle() {
        switch (page) {
            case PAGE_SYMBOL: return "符号 · " + SYMBOL_TABS[symbolTab];
            case PAGE_NUM: return "数字 · 九宫格";
            case PAGE_MORE: return "更多候选";
            case PAGE_CLIP: return "剪贴板 " + clipHistory.size() + "/" + CLIP_LIMIT;
            case PAGE_PANEL: return "设置";
            case PAGE_IME: return "输入方式";
            case PAGE_EMOJI: return "表情 · " + emojiTabs[emojiTab];
            case PAGE_PHRASE: return "常用语";
            case PAGE_SKIN: return "皮肤";
            case PAGE_LAYOUT: return "主题布局";
            case PAGE_VOICE: return "语音输入";
            case PAGE_ABOUT: return "关于";
            default: return "";
        }
    }

    private void updateCandidates() {
        if (page != PAGE_KEY) {
            titleView.setText(pageTitle());
            candidateRow.removeAllViews();
            // 「更多候选」页也把编码挂在上面，方便确认在挑哪一码的字
            String code = composing.toString();
            showCode(page == PAGE_MORE && code.length() > 0 ? codeLabel(code) : null);
            refreshHeader();
            return;
        }
        if (associating) {
            if (candidateActionBtn != null) {
                candidateActionBtn.setText("X");
                candidateActionBtn.setContentDescription("关闭当前联想词");
            }
            showCode(null);
            refreshHeader();
            return;
        }
        if (candidateActionBtn != null) {
            candidateActionBtn.setText("∨");
            candidateActionBtn.setContentDescription("展开更多候选");
        }
        String code = composing.toString();
        candidateRow.removeAllViews();
        if (english || code.isEmpty()) {
            // 没输入时不占那一行：工具栏直接归位，编码和候选一律隐藏
            showCode(null);
            refreshHeader();
            return;
        }
        // 笔画/拼音编码放到键盘框上方那行胶囊里，不挤在候选行
        showCode(codeLabel(code));
        candidateView(code);
        refreshHeader();
    }

    /** 查词用的编码：双拼必须还原成全拼，其余原样。 */
    private String queryCode(String code) {
        return "shuangpin".equals(mode) ? ShuangPin.toPinyin(code) : code;
    }

    /** 编码胶囊里显示什么：笔画转符号，双拼显示还原后的全拼，其余原样。 */
    private String codeLabel(String code) {
        if ("stroke".equals(mode)) return prettyCode(code);
        if ("shuangpin".equals(mode)) return ShuangPin.toPinyin(code);
        if ("pinyin9".equals(mode)) return t9Label(code);
        return code;
    }

    /** 九键的胶囊显示拼音而不是数字：333 → de；有多个组合时尾巴带个 ▸ 提示能点。 */
    private String t9Label(String digits) {
        List<String> combos = dict.t9Combos(digits);
        if (combos.isEmpty()) return digits;
        String cur = t9Combo.isEmpty() ? combos.get(0) : t9Combo;
        return combos.size() > 1 ? cur + " ▸" : cur;
    }

    /** 点胶囊：在合法的拼音组合之间轮换（de → fen → …），候选跟着换。 */
    private void cycleT9Combo() {
        List<String> combos = dict.t9Combos(composing.toString());
        if (combos.isEmpty()) return;
        t9ComboIdx = (t9ComboIdx + 1) % combos.size();
        t9Combo = combos.get(t9ComboIdx);
        updateCandidates();
    }

    /** 顶部编码胶囊：有编码就浮出来，没有就藏起来（位置留着，键盘高度不变）。 */
    private void showCode(String text) {
        if (composingView == null) return;
        if (text == null || text.isEmpty()) {
            composingView.setText("");
            composingView.setVisibility(View.GONE);
        } else {
            composingView.setText(text);
            composingView.setVisibility(View.VISIBLE);
        }
    }

    /** 编码胶囊底色跟着皮肤走。 */
    private void applyingChipBg() {
        GradientDrawable g = new GradientDrawable();
        g.setColor(cAccent);
        g.setCornerRadius(dp(12));
        composingView.setBackground(g);
    }

    /** 按编码铺候选词。 */
    private void candidateView(String code) {
        List<Dictionary.Entry> hits = dict.lookup(mode, queryCode(code), freqModel);
        // 九键里手动选过拼音组合（点胶囊切换）：按那个组合出词
        if ("pinyin9".equals(mode) && !t9Combo.isEmpty()) {
            List<Dictionary.Entry> comboHits =
                    dict.lookup("pinyin", t9Combo.replace(" ", ""), freqModel);
            if (!comboHits.isEmpty()) hits = comboHits;
        }
        // 候选行是横向滚动：上一轮滚到右边后，这一轮新的第一候选会被裁在左边看不见，
        // 所以每次重建都滚回开头，保证"第一个就是第一候选"。
        if (candidateBarView != null) candidateBarView.scrollTo(0, 0);
        // 拼音「逐字选择」：整串候选再长也可能是「化石」这种半截词，想写「优化师」就选不出来。
        // 所以按音节切开，把第一音节的单字补在后面，选一个只吃掉这一段字母，剩下的继续选。
        int cut = 0;
        List<Dictionary.Entry> singles = null;
        if ("pinyin".equals(mode) && code.length() >= 2) {
            cut = selectedPinyinFirstCut(code);
            if (cut > 0 && cut < code.length()) {
                singles = dict.singleChars(code.substring(0, cut), freqModel);
                if (singles.isEmpty()) singles = null;
            }
        }
        List<Dictionary.Entry> show = new ArrayList<>();
        // 已经在逐字组词途中（刚选过上一个字）：单字排前面，
        // 不然「huashi」会先给「化石」，想选「化」得翻好几页。
        boolean chaining = wordLearnChars.length() > 0;
        if (singles != null && chaining) show.addAll(singles);
        show.addAll(hits);
        if (singles != null && !chaining) show.addAll(singles);
        // 去重但不在查询层截断；常驻候选栏只渲染前 50 个，展开页使用完整集合。
        List<Dictionary.Entry> uniq = new ArrayList<>();
        java.util.HashSet<String> seenWords = new java.util.HashSet<>();
        for (Dictionary.Entry e : show) {
            if (seenWords.add(e.word)) uniq.add(e);
        }
        show = uniq;
        // 词库还在后台解析：给一句话说明，而不是让候选栏空着像坏了
        if (show.isEmpty() && !dictReady) {
            TextView waiting = new TextView(this);
            waiting.setText(dictFailed ? "词库加载失败，重开一次键盘试试" : "词库加载中…");
            waiting.setTextSize(15);
            waiting.setTextColor(cAccent);
            waiting.setGravity(Gravity.CENTER_VERTICAL);
            waiting.setAlpha(0.75f);
            waiting.setPadding(dp(11), 0, dp(11), 0);
            candidateRow.addView(waiting, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.MATCH_PARENT));
            return;
        }
        int visibleCount = Math.min(50, show.size());
        for (int i = 0; i < visibleCount; i++) {
            Dictionary.Entry e = show.get(i);
            TextView tv = new TextView(this);
            tv.setText(e.word);
            tv.setTextSize(20);
            tv.setTextColor(cText);
            tv.setGravity(Gravity.CENTER_VERTICAL);
            tv.setPadding(dp(11), 0, dp(11), 0);
            // 单字候选：只吃掉这个音节的字母；整词候选：整串清掉
            final int cutFor = (singles != null && e.word.length() == 1
                    && contains(singles, e)) ? cut : 0;
            // 带上位置：挑得越靠后，说明排序越不准，这个词提权越多
            final int pos = i;
            tv.setOnClickListener(v -> commit(e.word, cutFor, pos));
            candidateRow.addView(tv, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.MATCH_PARENT));
        }
        if (candidateBarView != null) {
            candidateBarView.post(() -> candidateBarView.scrollTo(0, 0));
        }
    }

    private static boolean contains(List<Dictionary.Entry> list, Dictionary.Entry e) {
        for (Dictionary.Entry x : list) {
            if (x == e) return true;
        }
        return false;
    }

    /**
     * 打开拼音「精确」切分选择。每个选项都由词库中真实存在的单字音节组成；
     * 例如 jian 可同时列出 jian 与 ji'an，最终由用户决定，不自动选定其中一种。
     */
    private void openPinyinSplitPicker() {
        String code = composing.toString();
        List<String> options = pinyinSplitOptions(code);
        if (options.isEmpty()) {
            Toast.makeText(this, "当前编码没有可用的完整音节切分", Toast.LENGTH_SHORT).show();
            return;
        }
        String[] labels = options.toArray(new String[0]);
        int checked = options.indexOf(selectedPinyinSplit);
        new AlertDialog.Builder(this)
                .setTitle("精确选择拼音切分")
                .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                    selectedPinyinSplit = labels[which];
                    dialog.dismiss();
                    updateCandidates();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    /** 枚举由真实单字音节组成的完整切分；长音节优先显示，但不替用户作选择。 */
    private List<String> pinyinSplitOptions(String code) {
        List<String> out = new ArrayList<>();
        if (code == null || code.isEmpty() || code.length() > 16) return out;
        collectPinyinSplits(code, 0, new StringBuilder(), out);
        return out;
    }

    private void collectPinyinSplits(String code, int pos, StringBuilder current,
                                     List<String> out) {
        if (out.size() >= 64) return;
        if (pos == code.length()) {
            if (current.length() > 0) out.add(current.toString());
            return;
        }
        int max = Math.min(code.length(), pos + 6);
        for (int end = max; end > pos; end--) {
            String syllable = code.substring(pos, end);
            // n / m 虽可能作为感叹字的特殊注音出现在词库中，不作为普通拼音音节边界。
            if (syllable.length() == 1
                    && !"a".equals(syllable) && !"o".equals(syllable) && !"e".equals(syllable)) {
                continue;
            }
            if (dict.singleChars(syllable).isEmpty()) continue;
            int oldLength = current.length();
            if (oldLength > 0) current.append("'");
            current.append(syllable);
            collectPinyinSplits(code, end, current, out);
            current.setLength(oldLength);
            if (out.size() >= 64) return;
        }
    }

    /**
     * 只采用用户明确选择的切分。未选择时返回 0，不再通过最长前缀自动猜测。
     * 返回首个音节长度，供逐字候选上屏时只消费这一段编码。
     */
    private int selectedPinyinFirstCut(String code) {
        if (selectedPinyinSplit == null || selectedPinyinSplit.indexOf("'") < 0) return 0;
        if (!selectedPinyinSplit.replace("'", "").equals(code)) return 0;
        return selectedPinyinSplit.indexOf("'");
    }

    /** 顶部那一行到底显示哪一个：工具栏 / 候选栏 / 面板标题。 */
    private void refreshHeader() {
        if (headerBox == null) return;
        boolean keyPage = page == PAGE_KEY;
        boolean typing = !english && composing.length() > 0;
        boolean showCandidates = keyPage && (associating || typing);
        if (pinyinExactBtn != null) {
            pinyinExactBtn.setVisibility(showCandidates && typing && "pinyin".equals(mode)
                    ? View.VISIBLE : View.GONE);
        }
        toolbarBar.setVisibility(showCandidates ? View.GONE : (keyPage ? View.VISIBLE : View.GONE));
        candidateBarWrap.setVisibility(showCandidates ? View.VISIBLE : View.GONE);
        titleBar.setVisibility(keyPage ? View.GONE : View.VISIBLE);
    }

    // ---------------- 用户动态词频 ----------------

    /**
     * 交给词库的「打字习惯」视图：次数 + 最后一次时间。
     * 词库只读这两个数，具体怎么排序由 Dictionary 决定。
     */
    private final Dictionary.Freq freqModel = new Dictionary.Freq() {
        @Override
        public int count(String word) {
            Integer n = userFreq.get(word);
            return n == null ? 0 : n;
        }

        @Override
        public long lastUsed(String word) {
            Long t = freqTime.get(word);
            return t == null ? 0 : t;
        }
    };

    private void loadUserFreq() {
        userFreq.clear();
        freqTime.clear();
        String raw = prefs.getString(FREQ_KEY, "");
        if (!raw.isEmpty()) {
            try {
                JSONObject obj = new JSONObject(raw);
                java.util.Iterator<String> it = obj.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    userFreq.put(k, obj.getInt(k));
                }
            } catch (JSONException ignored) {
            }
        }
        String times = prefs.getString(FREQ_TIME_KEY, "");
        if (!times.isEmpty()) {
            try {
                JSONObject obj = new JSONObject(times);
                java.util.Iterator<String> it = obj.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    freqTime.put(k, obj.getLong(k));
                }
            } catch (JSONException ignored) {
            }
        }
    }

    /** 写盘：次数和最后使用时间各一份 JSON（老版本只认次数，格式保持兼容）。 */
    private void saveUserFreq() {
        JSONObject obj = new JSONObject();
        for (java.util.Map.Entry<String, Integer> e : userFreq.entrySet()) {
            try {
                obj.put(e.getKey(), e.getValue());
            } catch (JSONException ignored) {
            }
        }
        JSONObject times = new JSONObject();
        for (java.util.Map.Entry<String, Long> e : freqTime.entrySet()) {
            try {
                times.put(e.getKey(), e.getValue());
            } catch (JSONException ignored) {
            }
        }
        prefs.edit()
                .putString(FREQ_KEY, obj.toString())
                .putString(FREQ_TIME_KEY, times.toString())
                .apply();
        freqDirty = false;
    }

    /** 攒 1.2 秒再写一次盘：连打一串字时不必每个字都序列化整个词频表。 */
    private void scheduleFreqSave() {
        if (freqSavePending) return;
        freqSavePending = true;
        uiHandler.postDelayed(() -> {
            freqSavePending = false;
            if (freqDirty) saveUserFreq();
        }, 1200);
    }

    private void bumpFreq(String word) {
        bumpFreq(word, -1);
    }

    /**
     * 记一次上屏。
     *
     * pos 是这次从候选栏里点的是第几个（0 起，-1 表示不是从候选里点的）。
     * 排在后面还被人挑出来，说明排序判断错了，多给点分让它下次靠前——
     * 这是「高频词前置」最直接的一手：错一次，下次就对了。
     */
    private void bumpFreq(String word, int pos) {
        if (!isChineseWord(word)) return;
        int add = pos < 0 ? 1 : (pos >= 6 ? 3 : pos >= 3 ? 2 : 1);
        int n = userFreq.containsKey(word) ? userFreq.get(word) : 0;
        if (n < FREQ_MAX) userFreq.put(word, Math.min(FREQ_MAX, n + add));
        freqTime.put(word, System.currentTimeMillis());
        freqDirty = true;
        scheduleFreqSave();
    }

    // ---------------- 剪贴板 ----------------

    private void loadClipHistory() {
        clipHistory.clear();
        String raw = prefs.getString(CLIP_KEY, "");
        if (raw.isEmpty()) return;
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                clipHistory.add(arr.getString(i));
            }
        } catch (JSONException ignored) {
        }
    }

    private void saveClipHistory() {
        JSONArray arr = new JSONArray();
        for (String s : clipHistory) arr.put(s);
        prefs.edit().putString(CLIP_KEY, arr.toString()).apply();
    }

    private void captureClip() {
        if (clipboard == null) return;
        try {
            android.content.ClipData clip = clipboard.getPrimaryClip();
            if (clip == null || clip.getItemCount() == 0) return;
            CharSequence text = clip.getItemAt(0).getText();
            if (text == null) return;
            String s = text.toString().trim();
            if (s.isEmpty() || s.length() > 500) return;
            clipHistory.remove(s);
            clipHistory.add(0, s);
            while (clipHistory.size() > CLIP_LIMIT) {
                clipHistory.remove(clipHistory.size() - 1);
            }
            saveClipHistory();
            if (page == PAGE_CLIP) buildKeyboard();
        } catch (SecurityException | IllegalStateException ignored) {
            // Android 10+ 后台读剪贴板受限；输入法弹出时会再抓一次
        }
    }
}
