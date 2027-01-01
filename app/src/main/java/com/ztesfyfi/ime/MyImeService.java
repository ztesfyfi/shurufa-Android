package com.ztesfyfi.ime;

import android.app.AlertDialog;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.VibrationEffect;
import android.os.Vibrator;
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
import android.text.InputType;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.view.Gravity;
import android.view.Window;
import android.view.WindowManager;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.atomic.AtomicLong;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** MyIME 输入法主体：拼音、双拼、五笔、笔画、英文及辅助面板。 */
public class MyImeService extends InputMethodService {

    private static final String PREF = "myime";
    /**
     * Local-only IME lifecycle diagnostics. Never log editor metadata, app identity,
     * composing text, candidates, or any other user-entered content.
     */
    private void logImeLifecycle(String event, boolean restarting) {
        boolean inputViewShown;
        try {
            inputViewShown = isInputViewShown();
        } catch (RuntimeException ignored) {
            inputViewShown = false;
        }
        CrashDiagnostics.log("ime", event,
                "shown=" + inputViewShown
                        + ",root=" + (rootView != null)
                        + ",windowToken=" + (rootView != null
                                && rootView.getWindowToken() != null)
                        + ",page=" + page
                        + ",restarting=" + restarting);
    }
    private static final String KEY_MODE = "default_mode";
    private static final String KEY_SKIN = "skin";
    private static final String KEY_SKIN_ID = "skin_id";
    private static final String KEY_HEIGHT = "key_height";
    /** 头部基准高度（不输入时工具栏铺满）；输入时与 CODE_CAPSULE_HEIGHT 合计后按 1/3 : 2/3 分给编码带和候选栏。 */
    private static final int HEADER_HEIGHT = 46;
    /** 候选栏基准高度（输入时占头部 2/3，编码带占 1/3）。 */
    private static final int CODE_CAPSULE_HEIGHT = 24;
    /** 同一句话连续打满 3 次，自动收进常用语。 */
    private static final int LEARN_MIN_COUNT = 3;
    private static final String KEY_SYMBOL_TAB = "last_symbol_tab";
    private static final String KEY_EMOJI_TAB = "last_emoji_tab";
    private static final String KEY_DEFAULT_ENGLISH = "default_english_mode";
    private static final String KEY_ONE_HAND = "one_hand_mode";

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
    private static final int PAGE_ABOUT = 10;
    private static final int PAGE_NUM = 11;
    private static final int PAGE_MORE = 12;

    /**
     * 词库。进程刚起时是一个空壳（任何查询都返回空），
     * 真正的词条由后台线程解析完再整体换上，主线程一秒都不等。
     */
    private volatile Dictionary dict;
    private volatile UModeDictionary uDict = new UModeDictionary();
    private int morePageIndex = 0;
    private int morePageCount = 1;
    /** 更多候选当前编码的结果缓存：翻页/滑动直接同步渲染，不再重新查询闪加载态。 */
    private List<Dictionary.Entry> lastMoreHits = new ArrayList<>();
    private java.util.Map<String, Integer> lastMoreCuts = new java.util.HashMap<>();
    private boolean moreHitsReady = false;
    /** 词库是否已经装好。没装好时不做「新词收录」，否则整词也会被当成新词收进来。 */
    private volatile boolean dictReady = false;
    /** 后台解析失败（一般是内存不够）。下次弹键盘会再试一次。 */
    private volatile boolean dictFailed = false;
    /** 防止失败重试或服务生命周期回调重复启动多个词库加载线程。 */
    private volatile boolean dictLoading = false;
    private ToneGenerator keyToneGenerator;
    private static final String KEY_KEY_SOUND = "key_sound_enabled";
    private static final String KEY_KEY_VIBRATE = "key_vibrate_enabled";
    private static final String KEY_KEY_FEEDBACK_LEVEL = "key_feedback_level";
    private static final String KEY_FOLLOW_SYSTEM_DARK = "follow_system_dark";

    private SharedPreferences prefs;
    /** Prevent already-posted main-thread callbacks from touching a destroyed IME service. */
    private volatile boolean serviceDestroyed = false;
    private String mode;
    private boolean english = false;
    /** 英文 26 键正在组合的单词；未提交到编辑框，候选点击后再上屏。 */
    private final StringBuilder englishComposing = new StringBuilder();
    /** 英文键盘当前是否大写（「大写」键切换，状态保持到再点一次）。 */
    private boolean enUpper = false;
    private int page = PAGE_KEY;
    private int symbolTab = 0;
    private int symbolTabScrollX = 0;
    private int emojiTab = 0;
    private int inputModeCategory = 0;
    private int emojiTabScrollX = 0;
    private boolean associating = false;
    private String assocBase = "";
    /** 联想链累计起来的整句，如「你」+「死我活」，用来对齐词库里的整词。 */
    private String assocChain = "";
    private int assocSteps = 0;
    /** 联想最多连点多少次（不输入编码，一直点联想词）。 */
    private static final int ASSOC_MAX = 10;
    private ClipboardManager clipboard;
    /** 当前编辑框是否为密码/明确禁止个性化学习的敏感输入框。 */
    private boolean sensitiveField = false;
    private boolean englishBeforeSensitive = false;
    private boolean clipboardListenerRegistered = false;
    private final ClipboardManager.OnPrimaryClipChangedListener clipboardListener = () -> {
        if (!sensitiveField) {
            try {
                captureClip();
            } catch (RuntimeException error) {
                android.util.Log.w("MyIME", "剪贴板监听处理失败", error);
            }
        }
    };
    // ---------------- 个人数据存储（ARCHITECTURE 第 5 层） ----------------
    // 自造词/常用语/词频/剪贴板/最近符号的存取都下沉到独立类，服务只做协调。
    private UserWordsStore userWordsStore;
    private PhraseStore phraseStore;
    private FreqTracker freqTracker;
    private ClipStore clipStore;
    private RecentSymbolsStore recentsStore;
    private String clipSearchQuery = "";
    private String phraseSearchQuery = "";
    private final android.os.Handler uiHandler =
            new android.os.Handler(android.os.Looper.getMainLooper());
    // 候选查询串行执行：避免快速连续按键时多个词库查询同时占用 CPU。
    private final java.util.concurrent.ThreadPoolExecutor candidateExecutor =
            CandidateTaskExecutor.create(r -> {
                Thread thread = new Thread(r, "MyIME-Candidates");
                thread.setPriority(Thread.NORM_PRIORITY - 1);
                return thread;
            });
    private volatile Future<?> activeCandidateTask;
    private final ExecutorService dictionaryWarmExecutor = Executors.newSingleThreadExecutor(r ->
            new Thread(r, "MyIME-DictionaryWarm"));
    // 自造词解析独立后台执行，避免偏好变更/同步时在主线程解析数千条词。
    // （executor 已随自造词存储迁入 UserWordsStore）
    // 主词库加载也纳入服务生命周期，避免裸线程在 IME 销毁后继续回调。
    private final ExecutorService dictionaryLoadExecutor = Executors.newSingleThreadExecutor(r ->
            new Thread(r, "MyIME-DictionaryLoad"));
    private final AtomicLong dictionaryLoadRequestId = new AtomicLong();
    private volatile Future<?> activeDictionaryLoadTask;
    private volatile boolean t9WarmQueued = false;
    private boolean resetInputStateOnStartView = true;
    // Invalidate queued/running T9 warm callbacks when this IME service is destroyed.
    private final AtomicLong dictionaryWarmRequestId = new AtomicLong();
    private final AtomicLong candidateRequestId = new AtomicLong();
    private final AtomicLong associationRequestId = new AtomicLong();
    private void refreshUserWordsAfterPreferenceChange() {
        loadUserWords();
        if (candidateRow != null) updateCandidates();
    }

    private final SharedPreferences.OnSharedPreferenceChangeListener userWordsPrefListener =
            (sharedPreferences, key) -> {
                if (serviceDestroyed || !UserWordsStore.PREF_KEY.equals(key)) return;
                String current = sharedPreferences.getString(UserWordsStore.PREF_KEY, "");
                if (userWordsStore == null || current.equals(userWordsStore.lastApplied())) return;
                uiHandler.post(() -> {
                    // Listener removal does not retract a callback already queued on the main thread.
                    if (serviceDestroyed) return;
                    // 设置页与输入法服务处于同一进程；prefs 变化后同步替换内存词库，
                    // 避免「设置已清空、当前 IME 仍继续给出旧自造词」。
                    refreshUserWordsAfterPreferenceChange();
                });
            };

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
    private static final String SHOW_RARE_KEY = "show_rare_chars";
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
    private LinearLayout panel;
    private LinearLayout oneHandSide;
    private FrameLayout headerBox;
    private LinearLayout toolbarBar;
    private LinearLayout candidateBarWrap;
    private HorizontalScrollView candidateBarView;
    private LinearLayout keyboardArea;
    private LinearLayout candidateRow;
    private TextView composingView;
    private TextView queryStatusView;
    private TextView candidateMoreButton;
    private LinearLayout titleBar;
    private TextView titleView;

    /** 九键当前选中的拼音组合（如 de）；空表示用默认（最可能的那个）。 */
    private String t9Combo = "";
    private int t9ComboIdx = -1;
    /** 用户明确选择的拼音音节切分，例如 ji'an；输入变化时立即失效。 */
    private String selectedPinyinSplit = "";
    private TextView pinyinExactButton;

    /** 首行工具栏 + 设置面板的图标。 */
    private static final String[][] PANEL_ITEMS = {
            {"⚙️", "设置"}, {"💬", "常用语"}, {"📋", "剪贴板"}, {"🎨", "皮肤"},
            {"🧩", "主题布局"}, {"✳️", "符号"}, {"😊", "表情"}, {"⌨️", "输入方式"}, {"🔄", "同步数据"},
            {"ℹ️", "关于"}};

    /** 所有可选输入方式；工具类入口不混入输入法模式。 */
    private static final String[][] INPUT_MODES = {
            {"拼", "拼音26键", "pinyin"},
            {"9", "拼音9键", "pinyin9"},
            {"双", "双拼", "shuangpin"},
            {"五", "86五笔", "wubi"},
            {"笔", "笔画", "stroke"},
            {"ABC", "英文26键", "english"},
            {"9", "英文9键", "english9"},
            {"粵", "粤拼", "jyutping"}};


    private static final String[] HEIGHT_NAMES = {"紧凑", "标准", "宽大"};
    private static final int[] HEIGHT_VALUES = {48, 56, 64};

    /** 候选字统一黑色 + 浅中性候选底色，避免皮肤切换导致候选颜色变化或黑字看不清。 */
    private static final int CANDIDATE_BG = Color.rgb(246, 247, 249);
    private static final int CANDIDATE_FIRST_BG = Color.rgb(226, 230, 236);
    private static final int CANDIDATE_BORDER = Color.rgb(218, 222, 228);

    /** 候选字统一黑色 + 浅中性底色（首选仅加中性浅底，不带主色）。 */
    private void styleCandidateText(TextView tv, boolean first) {
        tv.setTextColor(Color.BLACK);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(first ? CANDIDATE_FIRST_BG : Color.TRANSPARENT);
        bg.setCornerRadius(dp(10));
        tv.setBackground(bg);
    }

    /** 多页候选格子：浅底黑字，任何皮肤下都保持候选字纯黑可读。 */
    private void styleMoreCandidateCell(TextView tv) {
        tv.setTextColor(Color.BLACK);
        GradientDrawable g = new GradientDrawable();
        g.setOrientation(GradientDrawable.Orientation.TOP_BOTTOM);
        g.setColors(new int[]{Color.WHITE, CANDIDATE_BG});
        g.setCornerRadius(dp(10));
        g.setStroke(1, CANDIDATE_BORDER);
        tv.setBackground(g);
    }

    /** 搜狗符号面板的 20 个分类，另起一页显示。 */
    private static final String[] SYMBOL_TABS = {
            "最近", "中文", "英文", "网络", "数学", "角标", "序号", "音标", "拼音", "平假",
            "片假", "箭头", "特殊", "注音", "部首", "俄文", "希腊", "制表", "土音", "藏文"};

    private static final String[] SYMBOLS = {
            "， 。 ？ ！ 、 ； ： “ ” ‘ ’ （ ） 《 》 【 】 … — ～ · ￥ @ % # & * + - = /",
            // 中文：常用全角标点 + 少量高频全角符号，与主流输入法规模一致
            "， 。 、 ； ： ？ ！ “ ” ‘ ’ （ ） 《 》 〈 〉 【 】 〔 〕 〖 〗 「 」 『 』 "
                    + "… — ～ · ﹏ 〃 々 〆 〇 ￥ ％ ＃ ＆ ＊ ＠",
            // 英文：ASCII 可打印标点全集，不含生僻特殊符号
            ", . ? ! ; : ' \" ( ) [ ] { } < > / \\ | - _ + = & * # % @ ~ ^ $ `",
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
    private String[] emojiTabs = {"最近", "表情"};
    private String[] emojis = {"", ""};
    /** 表情网格分批渲染，避免手势分类 2300+ 个条目一次创建大量 View。 */
    private static final int EMOJI_BATCH_SIZE = 120;
    private int emojiVisibleCount = EMOJI_BATCH_SIZE;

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
                // 保留词库中的全部原始分类；不能只收录「表情/颜文字」，
                // 否则手势、动物、食物、活动、旅行、物件、符号、旗帜等分类会被整批丢弃。
                tabs.add(p[0]);
                data.add(p[1]);
            }
        } catch (java.io.IOException e) {
            e.printStackTrace();
        }
        // 「最近」固定在首位；原始分类顺序与内容保持一一对应。
        tabs.add(0, "最近");
        data.add(0, "");
        emojiTabs = tabs.toArray(new String[0]);
        emojis = data.toArray(new String[0]);
        if (emojiTab >= emojiTabs.length) emojiTab = 0;
    }

    private void loadRecentEmojis() {
        recentsStore.loadEmojis();
    }

    private void noteRecentEmoji(String emoji) {
        recentsStore.noteEmoji(emoji);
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
    public void onDestroy() {
        serviceDestroyed = true;
        uiHandler.removeCallbacksAndMessages(DELETE_REPEAT_TOKEN);
        candidateRequestId.incrementAndGet();
        dictionaryLoadRequestId.incrementAndGet();
        dictionaryWarmRequestId.incrementAndGet();
        Future<?> pendingDictionaryTask = activeDictionaryLoadTask;
        if (pendingDictionaryTask != null) pendingDictionaryTask.cancel(true);
        activeDictionaryLoadTask = null;
        if (userWordsStore != null) userWordsStore.shutdown();
        logImeLifecycle("onDestroy", false);
        candidateExecutor.shutdownNow();
        dictionaryWarmExecutor.shutdownNow();
        dictionaryLoadExecutor.shutdownNow();
        if (prefs != null) {
            prefs.unregisterOnSharedPreferenceChangeListener(userWordsPrefListener);
        }
        removeClipboardListener();
        if (keyToneGenerator != null) {
            try { keyToneGenerator.release(); } catch (RuntimeException ignored) {}
            keyToneGenerator = null;
        }
        super.onDestroy();
    }

    @Override
    public void onCreate() {
        super.onCreate();
        CrashDiagnostics.install(this);
        CrashDiagnostics.log("ime", "service_on_create", "service_created");
        prefs = getSharedPreferences(PREF, MODE_PRIVATE);
        prefs.registerOnSharedPreferenceChangeListener(userWordsPrefListener);
        // 先把空壳放上：6.3MB / 22.5 万行的解析绝不能占着主线程
        dict = Dictionary.empty(this);
        mode = prefs.getString(KEY_MODE, "stroke");
        english = "english".equals(mode);
        // 旧版本曾提供离线手写；该模式已移除，升级后回退到拼音。
        if ("handwriting".equals(mode)) {
            mode = "pinyin";
            prefs.edit().putString(KEY_MODE, mode).apply();
        }
        // v1.3 起整体压矮键盘（约占屏幕三分之一），老版本存的高度做一次迁移
        if (!prefs.getBoolean("height_v13", false)) {
            prefs.edit().putInt(KEY_HEIGHT, 56).putBoolean("height_v13", true).apply();
        }
        keyHeight = prefs.getInt(KEY_HEIGHT, 56) * heightBoost / 100;
        userWordsStore = new UserWordsStore(prefs, uiHandler, new UserWordsStore.Listener() {
            @Override public boolean serviceAlive() { return !serviceDestroyed; }
            @Override public Dictionary dictionary() { return dict; }
            @Override public void onUserWordsApplied() {
                if (candidateRow != null) updateCandidates();
            }
        });
        phraseStore = new PhraseStore(prefs);
        freqTracker = new FreqTracker(new SharedPrefsStore(prefs),
                (task, delayMillis) -> uiHandler.postDelayed(task, delayMillis));
        clipStore = new ClipStore(new SharedPrefsStore(prefs));
        recentsStore = new RecentSymbolsStore(prefs);
        loadUserFreq();
        loadDownrankedWords();
        loadUserWords();
        loadEmojiAssets();
        loadRecentEmojis();
        loadSkins();
        loadPhraseCounts();
        loadRecentSymbols();
        loadClipHistory();
        clipboard = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        // 剪贴板监听只在确认进入普通输入框后注册，避免服务刚创建时误读敏感字段。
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
        if (dictReady || dictLoading) return;
        dictLoading = true;
        dictFailed = false;
        final String warmMode = mode;
        final long requestId = dictionaryLoadRequestId.incrementAndGet();
        try {
            activeDictionaryLoadTask = dictionaryLoadExecutor.submit(() -> {
                Dictionary loaded;
                try {
                    loaded = Dictionary.load(getApplicationContext());
                    if (loaded.size() == 0) {
                        throw new IllegalStateException("词库为空");
                    }
                } catch (Exception | OutOfMemoryError error) {
                    if (Thread.currentThread().isInterrupted()
                            || requestId != dictionaryLoadRequestId.get()) return;
                    CrashDiagnostics.logException("dictionary", "main_load_failed", error);
                    android.util.Log.e("MyIME", "主词库加载失败", error);
                    uiHandler.post(() -> {
                        if (requestId != dictionaryLoadRequestId.get()) return;
                        activeDictionaryLoadTask = null;
                        dictLoading = false;
                        dictFailed = true;
                        if (candidateRow != null) updateCandidates();
                    });
                    return;
                }
                if (Thread.currentThread().isInterrupted()
                        || requestId != dictionaryLoadRequestId.get()) return;

                // U 拆字词库独立加载；失败不影响主词库可用性。
                UModeDictionary loadedU;
                try {
                    loadedU = UModeDictionary.load(getApplicationContext());
                } catch (Exception | OutOfMemoryError error) {
                    CrashDiagnostics.logException("dictionary", "u_dictionary_load_failed", error);
                    android.util.Log.w("MyIME", "U 拆字词库加载失败", error);
                    loadedU = new UModeDictionary();
                }
                if (Thread.currentThread().isInterrupted()
                        || requestId != dictionaryLoadRequestId.get()) return;
                try {
                    loaded.warm(warmMode);
                } catch (RuntimeException | OutOfMemoryError error) {
                    CrashDiagnostics.logException("dictionary", "index_warm_failed", error);
                    android.util.Log.w("MyIME", "词库索引预热失败", error);
                }
                if (Thread.currentThread().isInterrupted()
                        || requestId != dictionaryLoadRequestId.get()) return;
                final UModeDictionary readyUserDictionary = loadedU;
                uiHandler.post(() -> {
                    if (requestId != dictionaryLoadRequestId.get()) return;
                    activeDictionaryLoadTask = null;
                    dictLoading = false;
                    dictFailed = false;
                    uDict = readyUserDictionary;
                    onDictLoaded(loaded);
                });
            });
        } catch (java.util.concurrent.RejectedExecutionException error) {
            activeDictionaryLoadTask = null;
            dictLoading = false;
            dictFailed = !dictReady;
            android.util.Log.w("MyIME", "词库加载任务未提交：执行器已关闭", error);
        }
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
        scheduleModeIndexWarm();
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
        // 输入法窗口保持透明，避免键盘上方出现多余底色
        try {
            Window win = getWindow() == null ? null : getWindow().getWindow();
            if (win != null) win.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        } catch (Throwable ignored) {
        }
        try {
            View inputView = buildInputView();
            logImeLifecycle("onCreateInputView", false);
            return inputView;
        } catch (Throwable t) {
            // Keep the fallback UI, but retain the complete stack trace for crash diagnosis.
            CrashDiagnostics.logException("ime", "input_view_init_failed", t);
            android.util.Log.e("MyIME", "输入视图初始化失败", t);
            TextView err = new TextView(this);
            err.setText("键盘初始化失败，请把这行字发给我：\n" + t);
            err.setTextColor(Color.RED);
            err.setPadding(dp(16), dp(16), dp(16), dp(16));
            return err;
        }
    }

    private View buildInputView() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setGravity(Gravity.CENTER_VERTICAL);
        root.setBackgroundColor(Color.TRANSPARENT);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            int bottomInset = 0;
            if (Build.VERSION.SDK_INT >= 30) {
                bottomInset = insets.getInsets(WindowInsets.Type.navigationBars()).bottom;
            } else if (Build.VERSION.SDK_INT >= 20) {
                bottomInset = insets.getSystemWindowInsetBottom();
            }
            v.setPadding(v.getPaddingLeft(), v.getPaddingTop(),
                    v.getPaddingRight(), Math.max(0, bottomInset));
            return insets;
        });
        rootView = root;

        // 输入时：上 1/3 整条输入带显示当前编码（如 nihao），下 2/3 显示候选字。
        // 未输入时工具栏铺满头部，不再在工具栏下方留空白行。
        // 输入编码占顶部 1/3 的整条输入带：左对齐显示 "nihao"，候选占下面 2/3。
        composingView = new TextView(this);
        composingView.setSingleLine(true);
        composingView.setEllipsize(android.text.TextUtils.TruncateAt.START);
        composingView.setTextSize(15);
        composingView.setTextColor(cText);
        composingView.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        composingView.setPadding(dp(14), 0, dp(64), 0);
        composingView.setLetterSpacing(0.04f);
        applyCodeBandBackground();
        queryStatusView = new TextView(this);
        queryStatusView.setText("查询中…");
        queryStatusView.setSingleLine(true);
        queryStatusView.setTextSize(11);
        queryStatusView.setTextColor(adjustAlpha(cText, 0.58f));
        queryStatusView.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
        queryStatusView.setPadding(dp(6), 0, dp(12), 0);
        queryStatusView.setVisibility(View.GONE);

        composingView.setOnClickListener(v -> {
            if (associating) {
                exitAssociation();
            } else if ("pinyin9".equals(mode) && composing.length() > 0) {
                cycleT9Combo();
            }
        });

        // ---- 键盘框（自己的底色，和上面的编码胶囊分成两层） ----
        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        applyPanelBg();
        root.addView(panel, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        oneHandSide = new LinearLayout(this);
        oneHandSide.setOrientation(LinearLayout.VERTICAL);
        oneHandSide.setGravity(Gravity.CENTER);
        TextView oneHandRestore = new TextView(this);
        oneHandRestore.setText("↔");
        oneHandRestore.setTextSize(22);
        oneHandRestore.setTextColor(cAccent);
        oneHandRestore.setGravity(Gravity.CENTER);
        oneHandRestore.setContentDescription("恢复全宽键盘");
        oneHandRestore.setMinWidth(dp(48));
        oneHandRestore.setMinHeight(dp(48));
        oneHandRestore.setOnClickListener(v -> {
            prefs.edit().putString(KEY_ONE_HAND, "off").apply();
            applyOneHandLayout();
            if (page == PAGE_LAYOUT) buildKeyboard();
        });
        oneHandSide.addView(oneHandRestore, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(56)));
        root.addView(oneHandSide, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0));

        // 顶部区域固定占总高：不打字时工具栏铺满；打字时上 1/3 输入带 + 下 2/3 候选栏；
        // 面板页显示标题。三种状态共用同一块高度，键盘主体不会上下跳动。
        headerBox = new FrameLayout(this);
        panel.addView(headerBox, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(headerTotalDp())));

        // ① 工具栏：不输入时铺满整个头部，每个入口 = 图标 + 文字标签。
        toolbarBar = new LinearLayout(this);
        toolbarBar.setOrientation(LinearLayout.HORIZONTAL);
        toolbarBar.setGravity(Gravity.CENTER_VERTICAL);
        toolbarBar.setBackgroundColor(cKeyBg);
        toolbarBar.setPadding(dp(8), dp(4), dp(8), dp(4));
        buildToolbarItems();
        headerBox.addView(toolbarBar, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        // 编码输入带：占顶部 1/3 高度，整宽显示当前编码（如 nihao）。
        FrameLayout.LayoutParams codeLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, dp(codeRowDp()), Gravity.TOP);
        headerBox.addView(composingView, codeLp);
        composingView.setVisibility(View.GONE);
        FrameLayout.LayoutParams queryLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, dp(codeRowDp()), Gravity.TOP | Gravity.END);
        headerBox.addView(queryStatusView, queryLp);

        // ② 候选栏：占下面 2/3 高度，只有候选词 + 右侧「更多」。
        candidateBarWrap = new LinearLayout(this);
        candidateBarWrap.setOrientation(LinearLayout.HORIZONTAL);
        candidateBarWrap.setGravity(Gravity.CENTER_VERTICAL);
        candidateBarWrap.setBackgroundColor(CANDIDATE_BG);
        candidateBarWrap.setPadding(dp(6), 0, 0, 0);

        // 拼音精确切分入口独立于横向候选滚动区。
        pinyinExactButton = new TextView(this);
        pinyinExactButton.setText("精确");
        pinyinExactButton.setTextSize(13);
        pinyinExactButton.setTextColor(cAccent);
        pinyinExactButton.setGravity(Gravity.CENTER);
        pinyinExactButton.setPadding(dp(8), 0, dp(8), 0);
        pinyinExactButton.setContentDescription("选择拼音音节切分");
        pinyinExactButton.setVisibility(View.GONE);
        pinyinExactButton.setOnClickListener(v -> openPinyinSplitPicker());
        candidateBarWrap.addView(pinyinExactButton, new LinearLayout.LayoutParams(
                dp(48), LinearLayout.LayoutParams.MATCH_PARENT));

        candidateBarView = new CandidatePagingScrollView(this);
        candidateBarView.setHorizontalScrollBarEnabled(false);
        candidateBarView.setBackgroundColor(Color.TRANSPARENT);
        candidateBarView.setFillViewport(false);
        candidateBarView.setSmoothScrollingEnabled(true);
        candidateRow = new LinearLayout(this);
        candidateRow.setOrientation(LinearLayout.HORIZONTAL);
        candidateRow.setGravity(Gravity.CENTER_VERTICAL);
        candidateBarView.addView(candidateRow, new HorizontalScrollView.LayoutParams(
                HorizontalScrollView.LayoutParams.WRAP_CONTENT,
                HorizontalScrollView.LayoutParams.MATCH_PARENT));
        candidateBarWrap.addView(candidateBarView, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.MATCH_PARENT, 1));

        // 倒三角：显示更多待选词（没输入时才用来收起键盘）
        candidateMoreButton = new TextView(this);
        candidateMoreButton.setText("⋯");
        candidateMoreButton.setTextSize(20);
        candidateMoreButton.setTextColor(cText);
        candidateMoreButton.setGravity(Gravity.CENTER);
        candidateMoreButton.setContentDescription("更多候选");
        candidateMoreButton.setOnClickListener(v -> {
            if (associating) {
                // 联想状态下，右侧操作键用于退出联想，不应直接隐藏键盘。
                exitAssociation();
            } else if (page == PAGE_KEY && composing.length() > 0) {
                openMoreCandidates();
            } else {
                requestHideSelf(0);
            }
        });
        candidateBarWrap.addView(candidateMoreButton, new LinearLayout.LayoutParams(dp(42),
                LinearLayout.LayoutParams.MATCH_PARENT));
        // 候选行贴住头部下沿，占 2/3 高度；隐藏时保留占位，避免输入过程中按键整体跳动。
        FrameLayout.LayoutParams candLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, dp(candidateRowDp()), Gravity.BOTTOM);
        candLp.leftMargin = dp(6);
        candLp.rightMargin = dp(6);
        headerBox.addView(candidateBarWrap, candLp);
        candidateBarWrap.setVisibility(View.INVISIBLE);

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
        keyboardArea = new SwipePageLayout(this);
        keyboardArea.setOrientation(LinearLayout.VERTICAL);
        keyboardArea.setPadding(0, 0, 0, 0);
        panel.addView(keyboardArea, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        buildKeyboard();
        updateCandidates();
        applyOneHandLayout();
        // 电视遥控器 / 实体键盘：每个格子都要能被方向键选中，并按格子排好上下左右
        installFocusSupport(root);
        return root;
    }

    /** 全宽/左手/右手单手布局；空白侧保留一个 48dp 触控按钮。 */
    private void applyOneHandLayout() {
        if (rootView == null || panel == null || oneHandSide == null) return;
        String hand = prefs.getString(KEY_ONE_HAND, "off");
        rootView.removeView(panel);
        rootView.removeView(oneHandSide);
        if ("off".equals(hand)) {
            oneHandSide.setVisibility(View.GONE);
            rootView.addView(panel, new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
            return;
        }
        oneHandSide.setVisibility(View.VISIBLE);
        LinearLayout.LayoutParams panelLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.82f);
        LinearLayout.LayoutParams sideLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.18f);
        if ("left".equals(hand)) {
            rootView.addView(panel, panelLp);
            rootView.addView(oneHandSide, sideLp);
        } else {
            rootView.addView(oneHandSide, sideLp);
            rootView.addView(panel, panelLp);
        }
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
        on.setCornerRadius(dp(10));
        on.setStroke(Math.max(2, dp(tv ? 4 : 2)), color);
        GradientDrawable off = new GradientDrawable();
        off.setColor(Color.TRANSPARENT);
        off.setCornerRadius(dp(10));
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

    /** 工具栏：首项保留「设置」，其余只显示图标。 */
    /** 工具栏顺序和隐藏状态由设置页保存；「收起」始终保留一个可用入口。 */
    private void buildToolbarItems() {
        if (toolbarBar == null) return;
        toolbarBar.removeAllViews();
        String raw = prefs.getString("toolbar_order", "more,clip,emoji,symbols,mode,collapse");
        java.util.Set<String> hidden = new java.util.HashSet<>();
        String hiddenRaw = prefs.getString("toolbar_hidden", "");
        for (String id : hiddenRaw.split(",")) if (!id.isEmpty()) hidden.add(id);
        java.util.Map<String, Runnable> actions = new java.util.LinkedHashMap<>();
        actions.put("more", () -> openPanel());
        actions.put("clip", () -> openClipboard());
        actions.put("emoji", () -> openEmoji());
        actions.put("symbols", () -> openSymbols());
        actions.put("mode", () -> openImePanel());
        actions.put("collapse", () -> requestHideSelf(0));
        java.util.Map<String, String> labels = new java.util.LinkedHashMap<>();
        labels.put("more", "更多"); labels.put("clip", "剪贴板");
        labels.put("emoji", "表情"); labels.put("symbols", "符号");
        labels.put("mode", "输入方式"); labels.put("collapse", "收起");
        java.util.Map<String, String> icons = new java.util.LinkedHashMap<>();
        icons.put("clip", "📋"); icons.put("emoji", "😊");
        icons.put("symbols", "✳"); icons.put("mode", "⌨"); icons.put("collapse", "⌄");
        java.util.HashSet<String> added = new java.util.HashSet<>();
        for (String id : raw.split(",")) {
            if (!actions.containsKey(id) || !added.add(id)) continue;
            if (hidden.contains(id) && !"collapse".equals(id)) continue;
            View icon = "more".equals(id) ? appIconView() : iconText(icons.get(id));
            toolbarBar.addView(toolItem(icon, labels.get(id), v -> actions.get(id).run()));
        }
        for (String id : actions.keySet()) {
            if (!added.contains(id) && (!hidden.contains(id) || "collapse".equals(id))) {
                View icon = "more".equals(id) ? appIconView() : iconText(icons.get(id));
                toolbarBar.addView(toolItem(icon, labels.get(id), v -> actions.get(id).run()));
            }
        }
    }

    /** 工具栏单个入口：上图标下文字标签，等宽均分，撑满头部高度。 */
    private View toolItem(View icon, String label, View.OnClickListener listener) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setLayoutParams(new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.MATCH_PARENT, 1));
        box.addView(icon);
        TextView caption = new TextView(this);
        caption.setText(label == null ? "" : label);
        caption.setTextSize(10);
        caption.setTextColor(adjustAlpha(cText, 0.62f));
        caption.setSingleLine(true);
        caption.setGravity(Gravity.CENTER);
        caption.setFocusable(false);
        caption.setClickable(false);
        LinearLayout.LayoutParams captionLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        captionLp.topMargin = dp(3);
        box.addView(caption, captionLp);
        box.setContentDescription((label == null ? "工具" : label) + "工具");
        box.setFocusable(true);
        box.setOnClickListener(listener);
        return box;
    }

    /** 工具栏图标只显示图形本身；点击反馈由外层工具项提供，不给图标加底纹。 */
    private View iconText(String s) {
        TextView tv = new TextView(this);
        tv.setText(s);
        tv.setTextSize(19);
        tv.setTextColor(cText);
        tv.setGravity(Gravity.CENTER);
        tv.setBackgroundColor(Color.TRANSPARENT);
        tv.setLayoutParams(new LinearLayout.LayoutParams(dp(30), dp(30)));
        return tv;
    }

    /** 设置入口图标同样使用透明底，与其他工具栏图标保持一致。 */
    private View appIconView() {
        ImageView iv = new ImageView(this);
        iv.setImageResource(R.drawable.ic_app_lines);
        iv.setColorFilter(cText);
        iv.setBackgroundColor(Color.TRANSPARENT);
        iv.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        iv.setLayoutParams(new LinearLayout.LayoutParams(dp(30), dp(30)));
        return iv;
    }

    @Override
    public void onStartInput(EditorInfo info, boolean restarting) {
        super.onStartInput(info, restarting);
        logImeLifecycle("onStartInput", restarting);
        // 输入连接是否属于新编辑器，应以 onStartInput 为准；仅重新显示键盘视图时
        // 系统可能不会重新建立 InputConnection，不能因此清空用户正在输入的编码。
        resetInputStateOnStartView = !restarting;
    }

    @Override
    public void onStartInputView(EditorInfo info, boolean restarting) {
        super.onStartInputView(info, restarting);
        logImeLifecycle("onStartInputView:enter", restarting);
        boolean wasSensitiveField = sensitiveField;
        sensitiveField = isSensitiveField(info);
        if (sensitiveField && !wasSensitiveField) {
            englishBeforeSensitive = english;
            english = true; // 密码框使用英文按键，避免中文候选/联想参与输入。
        } else if (!sensitiveField && wasSensitiveField) {
            english = englishBeforeSensitive;
        }
        updateClipboardListener();
        // 同一个编辑框因系统 restart 而重新显示输入视图时，保留当前页面和正在输入的编码。
        // 避免系统短暂重启 IME 时清空候选/编码，打断连续输入。
        boolean preserveInputState = !resetInputStateOnStartView
                && wasSensitiveField == sensitiveField;
        resetInputStateOnStartView = false;
        if (!preserveInputState) {
            page = PAGE_KEY;
            associating = false;
            assocSteps = 0;
            assocBase = "";
            composing.setLength(0);
            assocChain = "";
            clearWordLearn();
        }
        if (sensitiveField) {
            // 密码框不保留上一个输入框的编码/联想状态，也不触碰剪贴板内容。
            composing.setLength(0);
            associating = false;
            assocBase = "";
            assocChain = "";
            assocSteps = 0;
            page = PAGE_KEY;
        }
        // 刚做过云同步：把内存里的词频和自造词换成本地新数据
        if (SyncClient.reloadNeeded) {
            SyncClient.reloadNeeded = false;
            loadUserFreq();
            loadDownrankedWords();
            loadUserWords();
        }
        // 上次后台加载失败（多是内存紧张），这次弹键盘再试一次
        if (dictFailed && !dictReady) {
            dictFailed = false;
            startDictLoad();
        }
        if (!sensitiveField) captureClip();
        // 启动阶段可能同时发生皮肤、模式、英文状态和输入框类型变化。
        // 先统一更新状态，最后只重建一次键盘，避免 removeAllViews() 连续触发布局闪动。
        boolean rebuildKeyboard = false;
        // 每次弹出键盘都重读皮肤清单：设置页刚导入的皮肤立刻能看到
        String beforeSkin = skinId;
        loadSkins();
        if (!beforeSkin.equals(skinId)) {
            refreshChromeColors();
            rebuildKeyboard = true;
        }
        String saved = prefs.getString(KEY_MODE, "stroke");
        if (!saved.equals(mode)) {
            mode = saved;
            composing.setLength(0);
            rebuildKeyboard = true;
        }
        if (wasSensitiveField != sensitiveField) {
            rebuildKeyboard = true;
        }
        // 默认英文模式单独保存，避免把英文26键伪装成词库模式写入 KEY_MODE。
        if (!sensitiveField) {
            boolean defaultEnglish = prefs.getBoolean(KEY_DEFAULT_ENGLISH, false);
            if (english != defaultEnglish) {
                english = defaultEnglish;
                enUpper = false;
                rebuildKeyboard = true;
            }
        }
        // 数字 / 电话类输入框直接弹九宫格
        if (info != null) {
            int cls = info.inputType & InputType.TYPE_MASK_CLASS;
            boolean numeric = cls == InputType.TYPE_CLASS_NUMBER
                    || cls == InputType.TYPE_CLASS_PHONE;
            if (numeric && page != PAGE_NUM) {
                page = PAGE_NUM;
                rebuildKeyboard = true;
            }
        }
        if (rebuildKeyboard) {
            buildKeyboard();
        }
        scheduleModeIndexWarm();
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
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        CrashDiagnostics.log("ime", "configuration_changed",
                "orientation=" + newConfig.orientation
                        + ",keyboardHidden=" + newConfig.keyboardHidden
                        + ",uiMode=" + (newConfig.uiMode & Configuration.UI_MODE_NIGHT_MASK));
        logImeLifecycle("onConfigurationChanged", false);
        if (prefs != null) applySkin();
        if (rootView != null && keyboardArea != null) {
            buildKeyboard();
            updateCandidates();
            refreshHeader();
            applyOneHandLayout();
            if (Build.VERSION.SDK_INT >= 20) rootView.requestApplyInsets();
        }
    }



    @Override
    public void onWindowShown() {
        super.onWindowShown();
        logImeLifecycle("onWindowShown", false);
        grabKeyFocus();
    }

    @Override
    public void onWindowHidden() {
        logImeLifecycle("onWindowHidden", false);
        super.onWindowHidden();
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

    /** 密码与应用明确声明不参与个性化学习的输入框统一按敏感字段处理。 */
    private boolean isSensitiveField(EditorInfo info) {
        if (info == null) return false;
        if ((info.imeOptions & EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0) return true;
        int type = info.inputType;
        int cls = type & InputType.TYPE_MASK_CLASS;
        int variation = type & InputType.TYPE_MASK_VARIATION;
        if (cls == InputType.TYPE_CLASS_NUMBER) {
            return variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD;
        }
        return cls == InputType.TYPE_CLASS_TEXT
                && (variation == InputType.TYPE_TEXT_VARIATION_PASSWORD
                || variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                || variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD);
    }

    private boolean isPasswordField(EditorInfo info) {
        return isSensitiveField(info);
    }

    private void updateClipboardListener() {
        if (clipboard == null) return;
        if (sensitiveField) {
            removeClipboardListener();
        } else if (!clipboardListenerRegistered) {
            try {
                clipboard.addPrimaryClipChangedListener(clipboardListener);
                clipboardListenerRegistered = true;
            } catch (RuntimeException error) {
                android.util.Log.w("MyIME", "无法注册剪贴板监听", error);
            }
        }
    }

    private void removeClipboardListener() {
        if (clipboard == null || !clipboardListenerRegistered) return;
        try {
            clipboard.removePrimaryClipChangedListener(clipboardListener);
        } catch (RuntimeException error) {
            android.util.Log.w("MyIME", "移除剪贴板监听失败", error);
        } finally {
            clipboardListenerRegistered = false;
        }
    }

    /**
     * 实体键盘 / 带键盘的遥控器（电视盒子很常见）：
     * 中文模式下字母不进文本框，先拼进编码里；英文模式原样交给应用。
     * 退格、空格、回车在有编码时也在这里消化，不然会出现「框里打了字母又跳出空格」。
     */
    private boolean handleHardwareKey(int keyCode, KeyEvent event) {
        // 敏感输入框完全交由宿主处理，不能截获退格、空格、回车或编码按键。
        if (isPasswordField(getCurrentInputEditorInfo())) return false;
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
        if (keyCode == KeyEvent.KEYCODE_SPACE) {
            if (typing) {
                commitFirstOrSpace();
                return true;
            }
            return false;
        }
        if (keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER) {
            if (typing) {
                enter();
                return true;
            }
            return false;
        }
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
    public void onFinishInputView(boolean finishingInput) {
        // 输入视图隐藏不等于编辑器结束：只取消过期查询，不清空 composing/page 状态。
        candidateRequestId.incrementAndGet();
        associationRequestId.incrementAndGet();
        cancelActiveCandidateTask();
        if (queryStatusView != null) queryStatusView.setVisibility(View.GONE);
        logImeLifecycle("onFinishInputView", finishingInput);
        super.onFinishInputView(finishingInput);
    }

    @Override
    public void onFinishInput() {
        candidateRequestId.incrementAndGet();
        removeClipboardListener();
        savePhraseCounts();
        // 收键盘时把攒着的词频落盘，避免进程被回收时丢数据
        freqTracker.flushIfDirty();
        logImeLifecycle("onFinishInput", false);
        super.onFinishInput();
    }

    /** 候选区按整屏翻页；触摸事件由滚动容器接管后再吸附到页边界。 */
    private final class CandidatePagingScrollView extends HorizontalScrollView {
        private float downX;

        CandidatePagingScrollView(Context context) {
            super(context);
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent event) {
            if (event.getAction() == MotionEvent.ACTION_DOWN) downX = event.getX();
            return super.onInterceptTouchEvent(event);
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            int action = event.getAction();
            boolean handled = super.onTouchEvent(event);
            if (action == MotionEvent.ACTION_UP) {
                float dx = event.getX() - downX;
                int pageWidth = Math.max(1, getWidth());
                int contentWidth = getChildCount() == 0 ? 0 : getChildAt(0).getWidth();
                int maxScroll = Math.max(0, contentWidth - pageWidth);
                int target;
                if (Math.abs(dx) > dp(36)) {
                    target = getScrollX() + (dx < 0 ? pageWidth : -pageWidth);
                } else {
                    target = Math.round(getScrollX() / (float) pageWidth) * pageWidth;
                }
                target = Math.max(0, Math.min(maxScroll, target));
                final int pageTarget = target;
                post(() -> smoothScrollTo(pageTarget, 0));
            }
            return handled;
        }
    }

    /** 面板内容容器：识别横向滑动，表情/符号/更多候选页左滑下一页、右滑上一页。 */
    private final class SwipePageLayout extends LinearLayout {
        private float downX, downY;
        private boolean intercepting;
        private int swipeTop = 0;

        SwipePageLayout(Context context) {
            super(context);
            setOrientation(LinearLayout.VERTICAL);
        }

        /** 顶栏（分类标签）区域不拦截，保证标签栏自身可横滑。 */
        void setSwipeTop(int px) {
            swipeTop = px;
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent event) {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                downX = event.getX();
                downY = event.getY();
                intercepting = false;
            } else if (action == MotionEvent.ACTION_MOVE && !intercepting
                    && downY >= swipeTop) {
                float dx = event.getX() - downX;
                float dy = event.getY() - downY;
                if (Math.abs(dx) > dp(22) && Math.abs(dx) > Math.abs(dy) * 1.4f) {
                    intercepting = true;
                }
            }
            return intercepting;
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_UP) {
                float dx = event.getX() - downX;
                if (intercepting && Math.abs(dx) > dp(36)) onPanelSwipe(dx < 0);
                intercepting = false;
            } else if (action == MotionEvent.ACTION_CANCEL) {
                intercepting = false;
            }
            return intercepting || super.onTouchEvent(event);
        }
    }

    /** 横向滑动切换表情/符号分类或更多候选的上一页/下一页；删除键随每一页网格显示。 */
    private void onPanelSwipe(boolean next) {
        int delta = next ? 1 : -1;
        if (page == PAGE_SYMBOL) {
            int target = symbolTab + delta;
            if (target >= 0 && target < SYMBOL_TABS.length) {
                symbolTabScrollX = 0;
                openSymbolsTab(target);
            }
        } else if (page == PAGE_EMOJI) {
            int target = emojiTab + delta;
            if (target >= 0 && target < emojiTabs.length) {
                emojiTabScrollX = 0;
                emojiTab = target;
                emojiVisibleCount = EMOJI_BATCH_SIZE;
                prefs.edit().putInt(KEY_EMOJI_TAB, emojiTab).apply();
                buildKeyboard();
                updateCandidates();
            }
        } else if (page == PAGE_MORE) {
            int target = morePageIndex + delta;
            if (target >= 0 && target < morePageCount && moreHitsReady) {
                morePageIndex = target;
                renderMorePage(lastMoreHits, lastMoreCuts);
            }
        }
    }

    private int headerHeightDp() {
        return getResources().getConfiguration().orientation
                == Configuration.ORIENTATION_LANDSCAPE ? 38 : HEADER_HEIGHT;
    }

    private int codeCapsuleHeightDp() {
        return getResources().getConfiguration().orientation
                == Configuration.ORIENTATION_LANDSCAPE ? 20 : CODE_CAPSULE_HEIGHT;
    }

    /** 顶部区域总高：工具栏铺满；输入时按 1/3 编码带 + 2/3 候选栏切分。 */
    private int headerTotalDp() {
        return Math.round((headerHeightDp() + codeCapsuleHeightDp()) * heightBoost / 100f);
    }

    /** 输入编码带高度（顶部 1/3）。 */
    private int codeRowDp() {
        return Math.max(18, Math.round(headerTotalDp() / 3f));
    }

    /** 候选栏高度（下面 2/3）。 */
    private int candidateRowDp() {
        return Math.max(28, headerTotalDp() - codeRowDp());
    }

    private int keyRowHeight() {
        return getResources().getConfiguration().orientation
                == Configuration.ORIENTATION_LANDSCAPE
                ? Math.max(42, keyHeight * 86 / 100) : keyHeight;
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    private static int adjustAlpha(int color, float factor) {
        return Color.argb(Math.round(Color.alpha(color) * factor),
                Color.red(color), Color.green(color), Color.blue(color));
    }

    /** 把颜色向目标色按比例混合（ratio 0~1）：键面明暗渐变、弱化文字都用它。 */
    private static int blendToward(int color, int target, float ratio) {
        return Color.argb(Color.alpha(color),
                Math.round(Color.red(color) + (Color.red(target) - Color.red(color)) * ratio),
                Math.round(Color.green(color) + (Color.green(target) - Color.green(color)) * ratio),
                Math.round(Color.blue(color) + (Color.blue(target) - Color.blue(color)) * ratio));
    }

    private static int lighten(int color, float ratio) {
        return blendToward(color, Color.WHITE, ratio);
    }

    private static int darken(int color, float ratio) {
        return blendToward(color, Color.BLACK, ratio);
    }

    /** 重新读皮肤清单：内置 8 套来自 assets，导入的搜狗皮肤来自 filesDir/skins。 */
    private void loadSkins() {
        try {
            skins = SkinStore.load(this);
            if (skins == null || skins.isEmpty()) throw new IllegalStateException("皮肤列表为空");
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
        } catch (RuntimeException error) {
            android.util.Log.e("MyIME", "皮肤加载失败，回退默认皮肤", error);
            try {
                skins = new ArrayList<>();
                skins.add(SkinStore.defaultSkin());
                skinId = skins.get(0).id;
                applySkin();
            } catch (RuntimeException fallbackError) {
                android.util.Log.e("MyIME", "默认皮肤加载失败", fallbackError);
                cKbBg = Color.rgb(245, 245, 245);
                cKeyBg = Color.WHITE;
                cGrayBg = Color.rgb(225, 225, 225);
                cStroke = Color.rgb(205, 205, 205);
                cText = Color.rgb(35, 35, 35);
                cAccent = Color.rgb(40, 120, 210);
            }
        }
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
        boolean followDark = prefs != null
                && prefs.getBoolean(KEY_FOLLOW_SYSTEM_DARK, true);
        boolean systemDark = (getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        if (followDark && systemDark) {
            cKbBg = Color.rgb(25, 27, 31);
            cKeyBg = Color.rgb(48, 51, 57);
            cGrayBg = Color.rgb(59, 63, 70);
            cStroke = Color.rgb(79, 84, 93);
            cText = Color.rgb(235, 237, 241);
            cAccent = Color.rgb(112, 166, 255);
        }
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
        openSettings(0);
    }

    private void openSettings(int section) {
        Intent i = new Intent(this, SettingsActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        i.putExtra("settings_section", section);
        startActivity(i);
    }

    private void closeToKeyboard() {
        scheduleModeIndexWarm();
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
        emojiTab = Math.max(0, Math.min(emojiTabs.length - 1,
                prefs.getInt(KEY_EMOJI_TAB, 0)));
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
        openSymbolsTab(Math.max(0, Math.min(SYMBOL_TABS.length - 1,
                prefs.getInt(KEY_SYMBOL_TAB, 0))));
    }

    /** 候选行最右的倒三角：把这一码的全部候选铺成一页，而不是收起键盘。 */
    private void openMoreCandidates() {
        if (composing.length() == 0) return;
        page = PAGE_MORE;
        morePageIndex = 0;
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
        symbolTab = Math.max(0, Math.min(SYMBOL_TABS.length - 1, tab));
        prefs.edit().putInt(KEY_SYMBOL_TAB, symbolTab).apply();
        if (symbolTab == 0) symbolTabScrollX = 0;
        composing.setLength(0);
        buildKeyboard();
        updateCandidates();
    }

    private void closeSymbols() {
        closeToKeyboard();
    }

    private void openClipboard() {
        if (sensitiveField) {
            Toast.makeText(this, "敏感输入框已禁用剪贴板", Toast.LENGTH_SHORT).show();
            return;
        }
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
            case 0: openSettings(0); break;
            case 1: openPhrase(); break;
            case 2: openClipboard(); break;
            case 3: openSkinPage(); break;
            case 4: openLayoutPage(); break;
            case 5: openSymbols(); break;
            case 6: openEmoji(); break;
            case 7: openImePanel(); break;
            case 8: doCloudSync(); break;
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
        if (!SyncClient.isConfigured(prefs)) {
            Toast.makeText(this, "请先配置 HTTPS Worker 地址和至少 32 个字符的 SYNC_TOKEN", Toast.LENGTH_LONG).show();
            openSettings(3);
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
                loadDownrankedWords();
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
        if (key == null || key.equals(mode)) return;
        prefs.edit().putString("last_mode", mode).apply();
        if (!"english".equals(key)) {
            prefs.edit().putBoolean(KEY_DEFAULT_ENGLISH, false).apply();
        }
        switch (key) {
            case "wubi":
            case "shuangpin":
            case "pinyin9":
            case "english9":
            case "jyutping":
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
                mode = key;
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
        englishComposing.setLength(0);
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
                LinearLayout.LayoutParams.MATCH_PARENT, dp(keyRowHeight())));
        return row;
    }

    private View spacer(int weight) {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(0, dp(keyRowHeight() - 6), weight));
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
        // 键面：纵向微渐变（上亮下暗）+ 极淡描边 + 小圆角，代替旧的纯色+硬描边。
        GradientDrawable g = new GradientDrawable();
        g.setOrientation(GradientDrawable.Orientation.TOP_BOTTOM);
        g.setColors(new int[]{lighten(cKeyBg, 0.14f), cKeyBg, darken(cKeyBg, 0.09f)});
        g.setCornerRadius(dp(10));
        g.setStroke(1, adjustAlpha(cStroke, 0.7f));
        b.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(Color.argb(34,
                        Color.red(cAccent), Color.green(cAccent), Color.blue(cAccent))), g, null));
        b.setElevation(dp(1));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(keyRowHeight() - 6), weight);
        // 触控键之间留出 3dp 缓冲，减少相邻字母键误触。
        lp.setMargins(dp(3), dp(3), dp(3), dp(3));
        b.setLayoutParams(lp);
        b.setOnTouchListener((view, event) -> {
            if (event.getAction() == MotionEvent.ACTION_DOWN) performKeyFeedback();
            return false;
        });
        if (special != null) b.setOnClickListener(special);
        else if (code != null) b.setOnClickListener(v -> onInput(code));
        return b;
    }

    private void performKeyFeedback() {
        if (prefs == null) return;
        if (prefs.getBoolean(KEY_KEY_VIBRATE, false)) {
            int level = Math.max(1, Math.min(3,
                    prefs.getInt(KEY_KEY_FEEDBACK_LEVEL, 2)));
            try {
                Vibrator vibrator = (Vibrator) getSystemService(VIBRATOR_SERVICE);
                if (vibrator != null && vibrator.hasVibrator()) {
                    int amplitude = level == 1 ? 45 : (level == 2 ? 110 : 210);
                    long duration = level == 1 ? 8 : (level == 2 ? 14 : 20);
                    if (Build.VERSION.SDK_INT >= 26) {
                        vibrator.vibrate(VibrationEffect.createOneShot(duration, amplitude));
                    } else {
                        vibrator.vibrate(duration);
                    }
                }
            } catch (RuntimeException error) {
                android.util.Log.w("MyIME", "按键振动不可用", error);
            }
        }
        if (prefs.getBoolean(KEY_KEY_SOUND, false)) {
            try {
                if (keyToneGenerator == null) keyToneGenerator =
                        new ToneGenerator(AudioManager.STREAM_SYSTEM, 35);
                keyToneGenerator.startTone(ToneGenerator.TONE_PROP_BEEP, 18);
            } catch (RuntimeException error) {
                android.util.Log.w("MyIME", "按键音不可用", error);
            }
        }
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
        // 角标弱化：不按底色硬编码，直接把文字色向键底色混 45%，任何皮肤都自适应。
        s.setSpan(new ForegroundColorSpan(blendToward(cText, cKeyBg, 0.45f)),
                0, num.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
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
        g.setOrientation(GradientDrawable.Orientation.TOP_BOTTOM);
        g.setColors(new int[]{lighten(cGrayBg, 0.10f), cGrayBg, darken(cGrayBg, 0.06f)});
        g.setCornerRadius(dp(10));
        b.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(Color.argb(34,
                        Color.red(cAccent), Color.green(cAccent), Color.blue(cAccent))), g, null));
        return b;
    }

    private TextView blueKey(String label, int weight, View.OnClickListener listener) {
        TextView b = key(label, null, weight, listener);
        GradientDrawable g = new GradientDrawable();
        g.setOrientation(GradientDrawable.Orientation.TOP_BOTTOM);
        g.setColors(new int[]{lighten(cAccent, 0.16f), cAccent, darken(cAccent, 0.10f)});
        g.setCornerRadius(dp(10));
        b.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(Color.argb(34,
                        Color.red(cAccent), Color.green(cAccent), Color.blue(cAccent))), g, null));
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

    private static final Object DELETE_REPEAT_TOKEN = new Object();
    private static final long DELETE_HOLD_DELAY_MS = 350;
    private static final long DELETE_REPEAT_INTERVAL_MS = 75;

    /** 退格：短按删一个，长按按住连续回删（微信等编辑框也能连续删）。 */
    private TextView backspaceKey(int weight) {
        TextView b = grayKey("⌫", weight, null);
        attachRepeatDelete(b);
        return b;
    }

    /** 给任意退格键挂上「短按一次、长按连续」的回删行为。 */
    private void attachRepeatDelete(TextView b) {
        final boolean[] repeated = {false};
        final boolean[] suppressClick = {false};
        final Runnable[] repeat = new Runnable[1];
        repeat[0] = () -> {
            if (!b.isAttachedToWindow()) {
                uiHandler.removeCallbacksAndMessages(DELETE_REPEAT_TOKEN);
                return;
            }
            repeated[0] = true;
            backspace();
            uiHandler.postDelayed(repeat[0], DELETE_REPEAT_TOKEN, DELETE_REPEAT_INTERVAL_MS);
        };
        b.setOnTouchListener((view, event) -> {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                performKeyFeedback();
                repeated[0] = false;
                suppressClick[0] = false;
                uiHandler.removeCallbacksAndMessages(DELETE_REPEAT_TOKEN);
                uiHandler.postDelayed(repeat[0], DELETE_REPEAT_TOKEN, DELETE_HOLD_DELAY_MS);
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                uiHandler.removeCallbacksAndMessages(DELETE_REPEAT_TOKEN);
                if (repeated[0]) suppressClick[0] = true;
            }
            return false;
        });
        b.setOnClickListener(v -> {
            if (suppressClick[0]) {
                suppressClick[0] = false;
                return;
            }
            backspace();
        });
        b.setOnLongClickListener(null);
    }

    /** 面板里的大格子：图标 + 名称。 */
    private View tile(String icon, String label, boolean active, View.OnClickListener listener) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        GradientDrawable g = new GradientDrawable();
        g.setOrientation(GradientDrawable.Orientation.TOP_BOTTOM);
        g.setColors(active
                ? new int[]{lighten(cAccent, 0.14f), cAccent, darken(cAccent, 0.10f)}
                : new int[]{lighten(cKeyBg, 0.10f), cKeyBg, darken(cKeyBg, 0.06f)});
        g.setCornerRadius(dp(12));
        g.setStroke(1, active ? cAccent : adjustAlpha(cStroke, 0.7f));
        box.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(Color.argb(28,
                        Color.red(cAccent), Color.green(cAccent), Color.blue(cAccent))), g, null));
        box.setElevation(dp(1));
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
        box.setContentDescription(label + (active ? "，当前选中" : ""));
        box.setOnClickListener(listener);
        box.setOnLongClickListener(v -> {
            if (page != PAGE_IME) return false;
            String previous = prefs.getString("last_mode", "");
            if (previous.isEmpty() || previous.equals(mode)) {
                Toast.makeText(this, "还没有上一次输入方式", Toast.LENGTH_SHORT).show();
                return true;
            }
            switchInputMode(previous);
            Toast.makeText(this, "已快速切换到 " + modeLabel(previous), Toast.LENGTH_SHORT).show();
            return true;
        });
        return box;
    }

    private String modeLabel(String key) {
        switch (key) {
            case "pinyin": return "拼音";
            case "pinyin9": return "拼音9键";
            case "shuangpin": return "双拼";
            case "wubi": return "五笔";
            case "stroke": return "笔画";
            case "u": return "U拆字";
            case "jyutping": return "粤拼";
            case "english": return "英文";
            case "english9": return "英文9键";
            default: return key;
        }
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

    /** 输入方式统一八宫格：当前模式高亮，长按任一模式即可设为默认。 */
    private void buildImePanelPage() {
        int rowH = keyHeight * 3 / 2;
        for (int r = 0; r < 2; r++) {
            LinearLayout row = panelRow(rowH);
            for (int c = 0; c < 4; c++) {
                int idx = r * 4 + c;
                String[] item = INPUT_MODES[idx];
                String key = item[2];
                boolean active = "english".equals(key)
                        ? english && !"english9".equals(mode)
                        : key.equals(mode);
                row.addView(modeTile(item[0], item[1], key, active,
                        v -> switchInputMode(key)));
            }
        }
        TextView hint = new TextView(this);
        hint.setText("轻触切换输入方式 · 长按设为默认");
        hint.setTextSize(12);
        hint.setTextColor(cText);
        hint.setGravity(Gravity.CENTER);
        keyboardArea.addView(hint, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(30)));

        LinearLayout bottom = newRow();
        bottom.addView(grayKey("返回键盘", 4, v -> closeToKeyboard()));
        bottom.addView(grayKey("收起", 2, v -> requestHideSelf(0)));
    }

    private View modeTile(String icon, String label, String modeKey, boolean active,
                          View.OnClickListener listener) {
        View tile = tile(icon, label, active, listener);
        tile.setOnLongClickListener(v -> {
            SharedPreferences.Editor edit = prefs.edit();
            if ("english".equals(modeKey)) {
                edit.putBoolean(KEY_DEFAULT_ENGLISH, true);
            } else {
                edit.putBoolean(KEY_DEFAULT_ENGLISH, false);
                edit.putString(KEY_MODE, modeKey);
            }
            edit.apply();
            Toast.makeText(this, "已将「" + label + "」设为默认输入方式",
                    Toast.LENGTH_SHORT).show();
            return true;
        });
        return tile;
    }

    private View blankTile() {
        View v = new View(this);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.MATCH_PARENT, 1);
        lp.setMargins(dp(3), dp(3), dp(3), dp(3));
        v.setLayoutParams(lp);
        return v;
    }

    /** 表情/符号面板顶栏：只放分类标签横滑，删除键归到每一页的内容网格右上角。 */
    private LinearLayout panelHeader(String[] names, int active,
                                     java.util.function.IntConsumer onSelect) {
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setBackgroundColor(cKeyBg);
        header.setPadding(dp(6), dp(2), dp(6), dp(2));
        HorizontalScrollView tabs = new HorizontalScrollView(this);
        tabs.setBackgroundColor(cKeyBg);
        tabs.setHorizontalScrollBarEnabled(false);
        tabs.setSmoothScrollingEnabled(true);
        tabs.setFillViewport(false);
        LinearLayout tabRow = new LinearLayout(this);
        tabRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < names.length; i++) {
            TextView tv = new TextView(this);
            tv.setText(names[i]);
            tv.setTextSize(14);
            tv.setPadding(dp(12), dp(7), dp(12), dp(7));
            if (i == active) {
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
            tv.setOnClickListener(v -> onSelect.accept(idx));
            tabRow.addView(tv);
        }
        tabs.addView(tabRow);
        header.addView(tabs, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT));
        return header;
    }

    /** 分类切换/滑动翻页后，确保当前分类标签在横向标签栏里可见。 */
    private void ensureTabVisible(LinearLayout header, int active) {
        if (header == null || header.getChildCount() == 0) return;
        HorizontalScrollView tabs = (HorizontalScrollView) header.getChildAt(0);
        LinearLayout tabRow = (LinearLayout) tabs.getChildAt(0);
        tabs.post(() -> {
            View child = active >= 0 && active < tabRow.getChildCount()
                    ? tabRow.getChildAt(active) : null;
            if (child == null) return;
            int left = child.getLeft(), right = child.getRight();
            int scroll = tabs.getScrollX();
            if (left < scroll) tabs.scrollTo(Math.max(0, left - dp(8)), 0);
            else if (right > scroll + tabs.getWidth()) {
                tabs.scrollTo(right - tabs.getWidth() + dp(8), 0);
            }
        });
    }

    /** 表情页：分类标签 + 每页首行右上角删除键 + 分批加载网格。 */
    private void buildEmojiPage() {
        final HorizontalScrollView[] tabsHolder = new HorizontalScrollView[1];
        LinearLayout header = panelHeader(emojiTabs, emojiTab, idx -> {
            if (tabsHolder[0] != null) emojiTabScrollX = tabsHolder[0].getScrollX();
            emojiTab = idx;
            emojiVisibleCount = EMOJI_BATCH_SIZE;
            prefs.edit().putInt(KEY_EMOJI_TAB, emojiTab).apply();
            buildKeyboard();
            updateCandidates();
        });
        keyboardArea.addView(header, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(42)));
        final int savedScroll = emojiTabScrollX;
        HorizontalScrollView tabs = (HorizontalScrollView) header.getChildAt(0);
        tabsHolder[0] = tabs;
        tabs.post(() -> tabs.scrollTo(savedScroll, 0));
        ensureTabVisible(header, emojiTab);

        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(false);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        String rawItems = emojiTab == 0 ? String.join(" ", recentsStore.emojis) : emojis[emojiTab];
        String[] items = rawItems == null || rawItems.trim().isEmpty()
                ? new String[0] : rawItems.trim().split("\\s+");
        boolean kaomoji = "颜文字".equals(emojiTabs[emojiTab]);
        int cols = kaomoji ? 2 : 6;
        if (items.length == 0) {
            TextView empty = new TextView(this);
            empty.setText(emojiTab == 0 ? "最近使用的表情会显示在这里" : "暂无内容");
            empty.setTextSize(13);
            empty.setTextColor(cText);
            empty.setGravity(Gravity.CENTER);
            grid.addView(empty, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(keyHeight)));
            LinearLayout delRow = new LinearLayout(this);
            delRow.setOrientation(LinearLayout.HORIZONTAL);
            delRow.setPadding(sidePad(), 0, sidePad(), 0);
            delRow.setGravity(Gravity.CENTER_VERTICAL);
            delRow.addView(spacer(cols - 1));
            delRow.addView(backspaceKey(1));
            grid.addView(delRow, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(keyHeight)));
        } else {
            appendEmojiBatch(grid, items, 0,
                    Math.min(items.length, Math.max(EMOJI_BATCH_SIZE, emojiVisibleCount)),
                    cols, kaomoji, true);
        }
        content.addView(grid, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        if (items.length > emojiVisibleCount) {
            TextView more = new TextView(this);
            more.setText("加载更多（" + Math.min(emojiVisibleCount, items.length)
                    + "/" + items.length + "）");
            more.setTextSize(14);
            more.setTextColor(cAccent);
            more.setGravity(Gravity.CENTER);
            more.setMinHeight(dp(48));
            more.setOnClickListener(v -> {
                int oldCount = Math.min(items.length, emojiVisibleCount);
                emojiVisibleCount = Math.min(items.length, emojiVisibleCount + EMOJI_BATCH_SIZE);
                int oldY = sv.getScrollY();
                appendEmojiBatch(grid, items, oldCount, emojiVisibleCount, cols, kaomoji, false);
                content.removeView(more);
                if (emojiVisibleCount < items.length) {
                    more.setText("加载更多（" + emojiVisibleCount + "/" + items.length + "）");
                    content.addView(more);
                }
                sv.post(() -> sv.scrollTo(0, oldY));
            });
            content.addView(more, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(48)));
        }
        sv.addView(content);
        keyboardArea.addView(sv, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(keyHeight * 4)));
    }

    /** 只为当前批次创建表情 View；后续批次由用户主动加载。首行最后一格留给删除键。 */
    private void appendEmojiBatch(LinearLayout grid, String[] items, int start, int end,
                                  int cols, boolean kaomoji, boolean withDelete) {
        LinearLayout row = null;
        int index = start;
        int total = (end - start) + (withDelete ? 1 : 0);
        for (int slot = 0; slot < total; slot++) {
            if (slot % cols == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setPadding(sidePad(), 0, sidePad(), 0);
                row.setGravity(Gravity.CENTER_VERTICAL);
                grid.addView(row, new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, dp(keyHeight)));
            }
            if (withDelete && slot == cols - 1) {
                row.addView(backspaceKey(1));
                continue;
            }
            final String em = items[index++];
            TextView cell = key(em, null, 1, v -> {
                noteRecentEmoji(em);
                commit(em);
            });
            if (kaomoji) cell.setTextSize(12);
            row.addView(cell);
        }
        if (row != null) {
            int rest = total % cols;
            if (rest != 0 && end == items.length) {
                for (int i = rest; i < cols; i++) row.addView(spacer(1));
            }
        }
    }

    /** 符号面板：顶部分类切换 + 每页首行右上角删除键 + 可滚动符号网格。 */
    private void buildSymbolKeyboard() {
        final HorizontalScrollView[] tabsHolder = new HorizontalScrollView[1];
        LinearLayout header = panelHeader(SYMBOL_TABS, symbolTab, idx -> {
            if (tabsHolder[0] != null) symbolTabScrollX = tabsHolder[0].getScrollX();
            symbolTab = idx;
            prefs.edit().putInt(KEY_SYMBOL_TAB, symbolTab).apply();
            buildKeyboard();
            updateCandidates();
        });
        keyboardArea.addView(header, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(42)));
        HorizontalScrollView tabs = (HorizontalScrollView) header.getChildAt(0);
        tabsHolder[0] = tabs;
        final int savedScroll = symbolTabScrollX;
        tabs.post(() -> tabs.scrollTo(savedScroll, 0));
        ensureTabVisible(header, symbolTab);

        ScrollView sv = new ScrollView(this);
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        String[] items = symbolsForTab(symbolTab);
        LinearLayout row = null;
        // 删除键放在当前分类网格首行最右格（5 列中的第 5 格），切分类/滑动翻页都随页面重建在同一位置。
        int cellCount = items.length + 1;
        for (int i = 0; i < cellCount; i++) {
            if (i % 5 == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setPadding(sidePad(), 0, sidePad(), 0);
                row.setGravity(Gravity.CENTER_VERTICAL);
                grid.addView(row, new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, dp(keyHeight)));
            }
            if (i == 4) {
                row.addView(backspaceKey(2));
                continue;
            }
            final String sym = items[i < 4 ? i : i - 1];
            row.addView(key(sym, null, 2, v -> {
                noteSymbol(sym);
                commit(sym);
            }));
        }
        if (row != null) {
            int rest = cellCount % 5;
            if (rest != 0) {
                for (int i = rest; i < 5; i++) row.addView(spacer(2));
            }
        }
        sv.addView(grid);
        // 底部那行已去掉，靠顶部「← 键盘」返回；省下的高度多显示一行符号
        keyboardArea.addView(sv, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(keyHeight * 4)));
    }

    private void buildClipboardKeyboard() {
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setBackgroundColor(cKeyBg);
        head.setPadding(dp(6), dp(4), dp(6), dp(4));
        EditText search = new EditText(this);
        search.setSingleLine(true);
        search.setTextSize(13);
        search.setTextColor(cText);
        search.setHintTextColor(cText);
        search.setHint("搜索剪贴板");
        search.setText(clipSearchQuery);
        search.setPadding(dp(8), 0, dp(8), 0);
        search.setBackgroundColor(cGrayBg);
        head.addView(search, new LinearLayout.LayoutParams(0, dp(38), 1));
        TextView go = new TextView(this);
        go.setText("搜索");
        go.setTextColor(cAccent);
        go.setGravity(Gravity.CENTER);
        go.setPadding(dp(8), 0, dp(8), 0);
        go.setOnClickListener(v -> {
            clipSearchQuery = search.getText().toString().trim();
            buildKeyboard();
            updateCandidates();
        });
        head.addView(go);
        TextView clear = new TextView(this);
        clear.setText("清空");
        clear.setTextColor(cText);
        clear.setTextSize(13);
        clear.setPadding(dp(8), dp(4), dp(8), dp(4));
        clear.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setMessage("清空全部剪贴板记录？置顶项目也会一并清除。")
                .setNegativeButton("取消", null)
                .setPositiveButton("清空", (dialog, which) -> {
                    clipStore.clear();
                    buildKeyboard();
                    updateCandidates();
                }).show());
        head.addView(clear);
        keyboardArea.addView(head, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(44)));

        ScrollView sv = new ScrollView(this);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        List<String> filtered = new ArrayList<>();
        for (String value : clipStore.history) {
            if (clipSearchQuery.isEmpty() || value.toLowerCase(java.util.Locale.ROOT)
                    .contains(clipSearchQuery.toLowerCase(java.util.Locale.ROOT))) filtered.add(value);
        }
        if (filtered.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText(clipStore.history.isEmpty()
                    ? "还没有剪贴板记录。复制文字后会自动保存，最多 200 条。"
                    : "没有找到匹配内容，试试其他关键词。");
            empty.setTextColor(cText);
            empty.setTextSize(13);
            empty.setPadding(dp(12), dp(20), dp(12), dp(20));
            list.addView(empty);
        } else {
            for (String value : filtered) {
                LinearLayout item = new LinearLayout(this);
                item.setOrientation(LinearLayout.HORIZONTAL);
                item.setPadding(dp(6), dp(2), dp(6), dp(2));
                TextView tv = new TextView(this);
                tv.setText((clipStore.pinned.contains(value) ? "★ " : "") +
                        (value.length() > 40 ? value.substring(0, 40) + "…" : value));
                tv.setTextSize(16);
                tv.setTextColor(cText);
                tv.setPadding(dp(8), dp(10), dp(8), dp(10));
                tv.setLayoutParams(new LinearLayout.LayoutParams(0,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 1));
                tv.setContentDescription((clipStore.pinned.contains(value) ? "已置顶，" : "") + value);
                tv.setOnClickListener(v -> commitPlain(value));
                final float[] clipDownX = {0f};
                tv.setOnTouchListener((view, event) -> {
                    if (event.getAction() == MotionEvent.ACTION_DOWN) {
                        clipDownX[0] = event.getX();
                    } else if (event.getAction() == MotionEvent.ACTION_UP
                            && clipDownX[0] - event.getX() > dp(72)) {
                        clipStore.remove(value);
                        clipStore.savePinned();
                        clipStore.save();
                        buildKeyboard();
                        updateCandidates();
                        return true;
                    }
                    return false;
                });
                tv.setOnLongClickListener(v -> {
                    boolean pinned = clipStore.pinned.contains(value);
                    String pinAction = pinned ? "取消置顶" : "置顶";
                    new AlertDialog.Builder(this)
                            .setTitle("剪贴板操作")
                            .setItems(new String[]{pinAction, "删除"}, (dialog, which) -> {
                                if (which == 0) {
                                    clipStore.setPinned(value, !pinned);
                                    clipStore.reorder();
                                    clipStore.savePinned();
                                } else {
                                    clipStore.remove(value);
                                    clipStore.savePinned();
                                }
                                saveClipHistory();
                                buildKeyboard();
                                updateCandidates();
                            }).show();
                    return true;
                });
                item.addView(tv);
                TextView del = new TextView(this);
                del.setText("×");
                del.setTextSize(18);
                del.setTextColor(cText);
                del.setPadding(dp(12), dp(8), dp(12), dp(8));
                del.setOnClickListener(v -> {
                    clipStore.remove(value);
                    clipStore.savePinned();
                    clipStore.save();
                    buildKeyboard();
                    updateCandidates();
                });
                item.addView(del);
                final float[] swipeDownX = {0f};
                item.setOnTouchListener((view, event) -> {
                    if (event.getAction() == MotionEvent.ACTION_DOWN) {
                        swipeDownX[0] = event.getX();
                    } else if (event.getAction() == MotionEvent.ACTION_UP
                            && swipeDownX[0] - event.getX() > dp(72)) {
                        clipStore.remove(value);
                        clipStore.savePinned();
                        clipStore.save();
                        buildKeyboard();
                        updateCandidates();
                        return true;
                    }
                    return false;
                });
                item.setContentDescription("左滑删除，长按置顶或删除");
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

    private void reorderClipHistory() {
        clipStore.reorder();
    }

    // ---------------- 最近用过的符号 ----------------

    private void loadRecentSymbols() {
        recentsStore.loadSymbols();
    }

    private void saveRecentSymbols() {
        recentsStore.saveSymbols();
    }

    /** 点过的符号插到最前，最多留 30 个；下次打开符号页就在「常用」第一排。 */
    private void noteSymbol(String sym) {
        recentsStore.noteSymbol(sym);
    }

    /** 常用分类：最近用过的排前面，其余照原顺序补在后面。 */
    private String[] symbolsForTab(int tab) {
        String[] base = dedupSymbols(SYMBOLS[tab].trim().split(" "));
        if (tab != 0 || recentsStore.symbols.isEmpty()) return base;
        java.util.List<String> out = new ArrayList<>(recentsStore.symbols);
        java.util.Set<String> seen = new java.util.HashSet<>(out);
        for (String s : base) {
            if (seen.add(s)) out.add(s);
        }
        return out.toArray(new String[0]);
    }

    private static String[] dedupSymbols(String[] raw) {
        java.util.LinkedHashSet<String> set = new java.util.LinkedHashSet<>();
        for (String s : raw) {
            if (s != null && !s.isEmpty()) set.add(s);
        }
        return set.toArray(new String[0]);
    }

    /** 常用语：就在键盘这块区域里，点一条直接上屏，长按删掉。 */
    private void buildPhrasePage() {
        loadPinnedPhrases();
        List<String> allPhrases = sortedPhrases();
        List<String> phrases = new ArrayList<>();
        for (String phrase : allPhrases) {
            if (phraseSearchQuery.isEmpty() || phrase.toLowerCase(java.util.Locale.ROOT)
                    .contains(phraseSearchQuery.toLowerCase(java.util.Locale.ROOT))) {
                phrases.add(phrase);
            }
        }
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setBackgroundColor(cKeyBg);
        head.setPadding(dp(8), 0, dp(4), 0);
        TextView label = new TextView(this);
        label.setText("常用语 " + phrases.size() + "/" + PhraseStore.PHRASE_LIMIT + " · 按使用次数排序");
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
        clear.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("清空全部常用语？")
                .setMessage("将清空本机常用语、置顶项目和自动学习计数。云同步采用多设备合并，其他设备仍保留的常用语可能在下次同步时恢复。")
                .setNegativeButton("取消", null)
                .setPositiveButton("清空", (dialog, which) -> {
                    savePhrases(new ArrayList<>());
                    phraseStore.clearPinned();
                    phraseStore.clearCounts();
                    savePinnedPhrases();
                    savePhraseCounts();
                    buildKeyboard();
                    updateCandidates();
                }).show());
        head.addView(clear);
        keyboardArea.addView(head, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(32)));

        LinearLayout searchRow = new LinearLayout(this);
        searchRow.setOrientation(LinearLayout.HORIZONTAL);
        searchRow.setGravity(Gravity.CENTER_VERTICAL);
        searchRow.setPadding(dp(6), dp(3), dp(6), dp(3));
        EditText phraseSearch = new EditText(this);
        phraseSearch.setSingleLine(true);
        phraseSearch.setTextSize(13);
        phraseSearch.setTextColor(cText);
        phraseSearch.setHintTextColor(cText);
        phraseSearch.setHint("搜索常用语");
        phraseSearch.setText(phraseSearchQuery);
        phraseSearch.setPadding(dp(8), 0, dp(8), 0);
        phraseSearch.setBackgroundColor(cGrayBg);
        searchRow.addView(phraseSearch, new LinearLayout.LayoutParams(
                0, dp(38), 1));
        TextView searchAction = new TextView(this);
        searchAction.setText("搜索");
        searchAction.setTextColor(cAccent);
        searchAction.setGravity(Gravity.CENTER);
        searchAction.setPadding(dp(10), 0, dp(10), 0);
        searchAction.setOnClickListener(v -> {
            phraseSearchQuery = phraseSearch.getText().toString().trim();
            buildKeyboard();
            updateCandidates();
        });
        searchRow.addView(searchAction);
        keyboardArea.addView(searchRow, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(44)));

        ScrollView sv = new ScrollView(this);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        if (phrases.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText(allPhrases.isEmpty()
                    ? "还没有常用语。\n同一段话打满 3 次会自动收进来，\n按使用次数排序、最多留 200 条；\n也可以先在输入框里打好，再点右上角「＋存当前」。"
                    : "没有找到匹配的常用语，试试其他关键词。");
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
                TextView b = key((phraseStore.pinned.contains(p) ? "★ " : "")
                        + (p.length() > 8 ? p.substring(0, 8) + "…" : p), null, tv ? 6 : 2,
                        v -> commitPlain(p));
                b.setTextSize(14);
                b.setContentDescription((phraseStore.pinned.contains(p) ? "已置顶，" : "")
                        + p + "，长按切换置顶，左滑删除");
                b.setOnLongClickListener(v -> {
                    boolean nowPinned = phraseStore.togglePinned(p);
                    savePinnedPhrases();
                    Toast.makeText(this, nowPinned
                            ? "已置顶常用语" : "已取消置顶", Toast.LENGTH_SHORT).show();
                    buildKeyboard();
                    updateCandidates();
                    return true;
                });
                final float[] phraseDownX = {0f};
                b.setOnTouchListener((view, event) -> {
                    if (event.getAction() == MotionEvent.ACTION_DOWN) {
                        phraseDownX[0] = event.getX();
                    } else if (event.getAction() == MotionEvent.ACTION_UP
                            && phraseDownX[0] - event.getX() > dp(72)) {
                        removePhrase(p);
                        Toast.makeText(this, "已删除这条常用语", Toast.LENGTH_SHORT).show();
                        buildKeyboard();
                        updateCandidates();
                        return true;
                    }
                    return false;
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
        list.sort((a, b) -> {
            boolean ap = phraseStore.pinned.contains(a);
            boolean bp = phraseStore.pinned.contains(b);
            if (ap != bp) return ap ? -1 : 1;
            return Integer.compare(phraseStore.counts.getOrDefault(b, 1),
                    phraseStore.counts.getOrDefault(a, 1));
        });
        return list;
    }

    private void loadPinnedPhrases() {
        phraseStore.loadPinned();
    }

    private void savePinnedPhrases() {
        phraseStore.savePinned();
    }

    private List<String> loadPhrases() {
        return phraseStore.loadPhrases();
    }

    private void savePhrases(List<String> list) {
        phraseStore.savePhrases(list);
    }

    private void addPhrase(String s) {
        phraseStore.add(s);
    }

    private void removePhrase(String s) {
        phraseStore.remove(s);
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
        int n = phraseStore.noteCount(s);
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
        if (sensitiveField) {
            clearWordLearn();
            return;
        }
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
        java.util.LinkedHashMap<String, UserDictionary.Entry> userWords = userWordsStore.entries;
        if (userWords.containsKey(word)) return;
        UserDictionary.Entry learned = new UserDictionary.Entry(code, word, 8000);
        userWords.put(word, learned);
        while (userWords.size() > UserWordsStore.MAX_ENTRIES) {
            java.util.Iterator<java.util.Map.Entry<String, UserDictionary.Entry>> it =
                    userWords.entrySet().iterator();
            if (!it.hasNext()) break;
            java.util.Map.Entry<String, UserDictionary.Entry> eldest = it.next();
            dict.removeWord(eldest.getKey(), eldest.getValue().pinyin);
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
        userWordsStore.load();
    }

    private void saveUserWords() {
        userWordsStore.save();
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
        phraseStore.loadCounts();
    }

    private void savePhraseCounts() {
        phraseStore.saveCounts();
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
        TextView previewKey = new TextView(this);
        previewKey.setText("中  abc");
        previewKey.setTextSize(10);
        previewKey.setGravity(Gravity.CENTER);
        previewKey.setTextColor(Color.parseColor(c[4]));
        GradientDrawable previewBg = new GradientDrawable();
        previewBg.setColor(Color.parseColor(c[2]));
        previewBg.setCornerRadius(dp(5));
        previewBg.setStroke(dp(1), Color.parseColor(c[3]));
        previewKey.setBackground(previewBg);
        LinearLayout.LayoutParams previewLp = new LinearLayout.LayoutParams(
                dp(52), dp(24));
        previewLp.setMargins(0, dp(4), 0, 0);
        box.addView(previewKey, previewLp);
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
        i.putExtra("settings_section", 2);
        startActivity(i);
    }


    /** 编码输入带的底色：极淡主色，和下方候选区自然区分；随皮肤刷新。 */
    private void applyCodeBandBackground() {
        if (composingView == null) return;
        GradientDrawable band = new GradientDrawable();
        band.setColor(adjustAlpha(cAccent, 0.08f));
        composingView.setBackground(band);
        composingView.setTextColor(cText);
    }

    private void refreshChromeColors() {
        if (rootView != null) rootView.setBackgroundColor(Color.TRANSPARENT);
        applyPanelBg();
        if (toolbarBar != null) toolbarBar.setBackgroundColor(cKeyBg);
        if (candidateBarWrap != null) candidateBarWrap.setBackgroundColor(CANDIDATE_BG);
        if (candidateBarView != null) candidateBarView.setBackgroundColor(Color.TRANSPARENT);
        if (titleBar != null) titleBar.setBackgroundColor(cKeyBg);
        if (titleView != null) titleView.setTextColor(cText);
        applyCodeBandBackground();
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
        LinearLayout handRow = panelRow(keyHeight * 3 / 2);
        String hand = prefs.getString(KEY_ONE_HAND, "off");
        handRow.addView(tile("↔", "全宽", "off".equals(hand), v -> {
            prefs.edit().putString(KEY_ONE_HAND, "off").apply();
            applyOneHandLayout();
            buildKeyboard();
            updateCandidates();
        }));
        handRow.addView(tile("◀", "靠左", "left".equals(hand), v -> {
            prefs.edit().putString(KEY_ONE_HAND, "left").apply();
            applyOneHandLayout();
            buildKeyboard();
            updateCandidates();
        }));
        handRow.addView(tile("▶", "靠右", "right".equals(hand), v -> {
            prefs.edit().putString(KEY_ONE_HAND, "right").apply();
            applyOneHandLayout();
            buildKeyboard();
            updateCandidates();
        }));
        for (int i = 3; i < 5; i++) handRow.addView(blankTile());
        LinearLayout row2 = panelRow(keyHeight);
        TextView tip = new TextView(this);
        tip.setText("键盘高度会记住。横屏自动压缩主键行；单手模式会在空白侧保留恢复全宽按钮。");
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

    // ---------------- 键盘绘制 ----------------

    private void buildKeyboard() {
        CrashDiagnostics.log("ime", "build_keyboard", "page=" + page
                + ",root=" + (rootView != null)
                + ",area=" + (keyboardArea != null));
        logImeLifecycle("buildKeyboard", false);
        keyboardArea.removeAllViews();
        if (keyboardArea instanceof SwipePageLayout) {
            // 表情/符号顶栏是分类标签：只在内容区识别翻页手势。
            ((SwipePageLayout) keyboardArea).setSwipeTop(
                    (page == PAGE_SYMBOL || page == PAGE_EMOJI) ? dp(42) : 0);
        }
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
            case PAGE_ABOUT: buildAboutPage(); break;
            default:
                if (english) buildEnglishKeyboard();
                else if ("english9".equals(mode)) buildEnglishT9Keyboard();
                else if ("stroke".equals(mode)) buildStrokeKeyboard();
                else if ("wubi".equals(mode)) buildWubiKeyboard();
                else if ("pinyin9".equals(mode)) buildT9Keyboard();
                else buildPinyinKeyboard();
        }
    }

    /** 英文九键 T9：2–9 输入字母组合，1 为符号，0 为空格。 */
    private void buildEnglishT9Keyboard() {
        String[][] keys = {{"2", "ABC"}, {"3", "DEF"}, {"4", "GHI"},
                {"5", "JKL"}, {"6", "MNO"}, {"7", "PQRS"},
                {"8", "TUV"}, {"9", "WXYZ"}};
        for (int rowIndex = 0; rowIndex < 3; rowIndex++) {
            LinearLayout row = newRow();
            for (int col = 0; col < 3; col++) {
                int index = rowIndex * 3 + col;
                if (index == 0) {
                    row.addView(grayKey("符号", 2, v -> openSymbols()));
                } else if (index <= keys.length) {
                    String digit = keys[index - 1][0];
                    String letters = keys[index - 1][1];
                    row.addView(t9Key(digit, letters));
                } else {
                    row.addView(backspaceKey(2));
                }
            }
        }
        LinearLayout bottom = newRow();
        bottom.addView(grayKey("?123", 2, v -> openNumberPad()));
        bottom.addView(key("中文", null, 2, v -> switchInputMode("pinyin")));
        bottom.addView(key("0 空格", null, 4, v -> commitFirstOrSpace()));
        bottom.addView(key(".", null, 2, v -> commit(".")));
        bottom.addView(backspaceKey(2));
        bottom.addView(blueKey("Go", 2, v -> enter()));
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
        row4.addView(grayKey("空格", 3, v -> commitFirstOrSpace()));
        row4.addView(grayKey("中/英", 3, v -> toggleEnglish()));
        row4.addView(blueKey("发送", 2, v -> enter()));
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
        row3.addView(grayKey("⇧", 3, v -> {
            english = true;
            enUpper = true;
            composing.setLength(0);
            buildKeyboard();
            updateCandidates();
        }));
        for (char c : rows[2].toCharArray()) {
            String ch = String.valueOf(c);
            row3.addView(key(ch.toUpperCase(), ch, 2, null));
        }
        row3.addView(backspaceKey(3));
        LinearLayout row4 = newRow();
        row4.addView(grayKey("符", 2, v -> openSymbols()));
        row4.addView(grayKey("123", 2, v -> openNumberPad()));
        row4.addView(grayKey("，", 2, v -> commit("，")));
        row4.addView(grayKey("空格", 7, v -> commitFirstOrSpace()));
        row4.addView(grayKey("中/英", 2, v -> toggleEnglish()));
        row4.addView(blueKey("发送", 3, v -> enter()));
    }

    /** 拼音九键：按搜狗九宫格分组排列，2–9 输入拼音，0 直接上屏。 */
    private void buildT9Keyboard() {
        LinearLayout row1 = newRow();
        row1.addView(grayKey("，", 2, v -> commit("，")));
        row1.addView(t9Key("2", "abc"));
        row1.addView(t9Key("3", "def"));
        row1.addView(t9Key("4", "ghi"));
        row1.addView(backspaceKey(2));

        LinearLayout row2 = newRow();
        row2.addView(grayKey("。", 2, v -> commit("。")));
        row2.addView(t9Key("5", "jkl"));
        row2.addView(t9Key("6", "mno"));
        row2.addView(t9Key("7", "pqrs"));
        row2.addView(grayKey("重输", 2, v -> {
            composing.setLength(0);
            t9Combo = "";
            t9ComboIdx = -1;
            updateCandidates();
        }));

        LinearLayout row3 = newRow();
        row3.addView(grayKey("？", 2, v -> commit("？")));
        row3.addView(t9Key("8", "tuv"));
        row3.addView(t9Key("9", "wxyz"));
        row3.addView(grayKey("0", 2, v -> commit("0")));

        LinearLayout row4 = newRow();
        row4.addView(grayKey("符", 2, v -> openSymbols()));
        row4.addView(grayKey("123", 2, v -> openNumberPad()));
        row4.addView(grayKey("，", 2, v -> commit("，")));
        row4.addView(t9SpaceKey(7));
        row4.addView(grayKey("中/英", 2, v -> toggleEnglish()));
        row4.addView(blueKey("发送", 3, v -> enter()));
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

    /** 搜狗式 26 键布局：Shift + 字母 + 退格；底行提供符号、数字、标点、空格和发送。 */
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
        row3.addView(grayKey("⇧", 3, v -> {
            english = true;
            enUpper = true;
            composing.setLength(0);
            buildKeyboard();
            updateCandidates();
        }));
        for (char c : rows[2].toCharArray()) {
            row3.addView(key(upper(c), String.valueOf(c), 2, null));
        }
        row3.addView(backspaceKey(3));
        LinearLayout row4 = newRow();
        row4.addView(grayKey("符", 2, v -> openSymbols()));
        row4.addView(grayKey("123", 2, v -> openNumberPad()));
        row4.addView(grayKey("，", 2, v -> commit("，")));
        row4.addView(key("空格", null, 7, v -> commitFirstOrSpace()));
        row4.addView(grayKey("中/英", 2, v -> toggleEnglish()));
        row4.addView(blueKey("发送", 3, v -> enter()));
    }

    /** 「中/英」：切成 26 键英文键盘，按键直接上屏字母；第三行左端是「大写 / 小写」切换。 */
    private void buildEnglishKeyboard() {
        String[] rows = {"qwertyuiop", "asdfghjkl", "zxcvbnm"};
        LinearLayout row1 = newRow();
        for (char c : rows[0].toCharArray()) {
            final String ch = String.valueOf(enUpper ? Character.toUpperCase(c) : c);
            row1.addView(key(ch, null, 2, v -> onEnglishLetter(ch)));
        }
        LinearLayout row2 = newRow();
        row2.addView(spacer(1));
        for (char c : rows[1].toCharArray()) {
            final String ch = String.valueOf(enUpper ? Character.toUpperCase(c) : c);
            row2.addView(key(ch, null, 2, v -> onEnglishLetter(ch)));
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
            row3.addView(key(ch, null, 2, v -> onEnglishLetter(ch)));
        }
        row3.addView(backspaceKey(3));
        LinearLayout row4 = newRow();
        row4.addView(grayKey("?123", 3, v -> openSymbols()));
        row4.addView(key(".", null, 3, v -> commitEnglishPunctuation(".")));
        row4.addView(key("space", null, 8, v -> commitEnglishSpace()));
        row4.addView(key("中文", null, 3, v -> toggleEnglish()));
        row4.addView(blueKey("Go", 3, v -> enter()));
    }

    /** 英文按键只更新组合串；不逐字上屏，避免补全时需要反复删除编辑框内容。 */
    private void onEnglishLetter(String letter) {
        if (letter == null || letter.isEmpty()) return;
        englishComposing.append(letter);
        updateCandidates();
    }

    /** 显示英文离线词表中的前缀补全候选，并复用持久化个人词频排序。 */
    private void showEnglishCandidates() {
        candidateRow.removeAllViews();
        String prefix = englishComposing.toString();
        boolean predictingNext = prefix.isEmpty();
        String previous = predictingNext ? previousEnglishWord() : "";
        if (predictingNext && previous.isEmpty()) return;
        List<Dictionary.Entry> suggestions = dict == null
                ? new ArrayList<>() : (predictingNext
                ? dict.predictEnglishNext(previous, freqModel())
                : dict.lookupEnglishPrefix(prefix, freqModel()));
        if (suggestions.isEmpty()) {
            TextView literal = new TextView(this);
            literal.setText(prefix);
            literal.setTextSize(18);
            literal.setTextColor(Color.BLACK);
            literal.setGravity(Gravity.CENTER_VERTICAL);
            literal.setPadding(dp(10), 0, dp(10), 0);
            candidateRow.addView(literal, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT));
            return;
        }
        for (int i = 0; i < suggestions.size(); i++) {
            String word = suggestions.get(i).word;
            TextView item = new TextView(this);
            item.setText(predictingNext ? formatEnglishCandidate(word, previous) : formatEnglishCandidate(word, prefix));
            item.setTextSize(i == 0 ? 20 : 18);
            styleCandidateText(item, i == 0);
            if (i == 0) item.setTypeface(null, android.graphics.Typeface.BOLD);
            item.setGravity(Gravity.CENTER);
            item.setPadding(dp(9), 0, dp(9), 0);
            item.setMinWidth(dp(42));
            String selectedWord = formatEnglishCandidate(word, predictingNext ? previous : prefix);
            item.setOnClickListener(v -> commitEnglishWord(selectedWord, false));
            candidateRow.addView(item, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT));
        }
    }

    private String formatEnglishCandidate(String word, String prefix) {
        if (prefix != null && !prefix.isEmpty() && Character.isUpperCase(prefix.charAt(0))) {
            return Character.toUpperCase(word.charAt(0)) + word.substring(1);
        }
        return word;
    }

    private String previousEnglishWord() {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return "";
        CharSequence before = ic.getTextBeforeCursor(48, 0);
        if (before == null || before.length() == 0
                || !Character.isWhitespace(before.charAt(before.length() - 1))) return "";
        String text = before.toString().trim().toLowerCase(java.util.Locale.ROOT);
        if (text.isEmpty()) return "";
        int end = text.length();
        int start = end;
        while (start > 0 && ((text.charAt(start - 1) >= 'a' && text.charAt(start - 1) <= 'z')
                || text.charAt(start - 1) == '\'')) start--;
        return start < end ? text.substring(start, end) : "";
    }

    private void commitEnglishWord(String word, boolean addSpace) {
        InputConnection ic = getCurrentInputConnection();
        String previous = previousEnglishWord();
        if (ic != null) ic.commitText(word + (addSpace ? " " : ""), 1);
        if (!sensitiveField && freqTracker != null) {
            freqTracker.bump(word);
            if (!previous.isEmpty()) freqTracker.bump("@enbigram:" + previous
                    + ":" + word.toLowerCase(java.util.Locale.ROOT));
        }
        englishComposing.setLength(0);
        updateCandidates();
    }

    private void commitEnglishPunctuation(String punctuation) {
        if (englishComposing.length() > 0) {
            commitEnglishWord(englishComposing.toString(), false);
        }
        InputConnection ic = getCurrentInputConnection();
        if (ic != null) ic.commitText(punctuation, 1);
        updateCandidates();
    }

    private void commitEnglishSpace() {
        if (englishComposing.length() == 0) {
            InputConnection ic = getCurrentInputConnection();
            if (ic != null) ic.commitText(" ", 1);
            updateCandidates();
            return;
        }
        String typed = englishComposing.toString();
        List<Dictionary.Entry> suggestions = dict == null
                ? new ArrayList<>() : dict.lookupEnglishPrefix(typed, freqModel());
        String selected = typed;
        if (!suggestions.isEmpty() && suggestions.get(0).word.equalsIgnoreCase(typed)) {
            selected = suggestions.get(0).word;
        }
        commitEnglishWord(selected, true);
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
                } else if ("⌫".equals(label)) {
                    row.addView(backspaceKey(r == 3 ? 5 : 2));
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
        final long requestId = candidateRequestId.incrementAndGet();
        moreHitsReady = false;
        final String code = composing.toString();
        final String requestedMode = mode;
        final String lookupCode = queryCode(code);
        final int firstCut = "pinyin".equals(requestedMode) ? selectedPinyinFirstCut(code) : 0;
        final boolean chaining = wordLearnChars.length() > 0;
        final Dictionary dictionarySnapshot = dict;
        final UModeDictionary userDictionarySnapshot = uDict;
        final Dictionary.Freq queryFreq = snapshotFreqModel();
        TextView loading = new TextView(this);
        loading.setText("正在整理候选…");
        loading.setTextSize(14);
        loading.setTextColor(cText);
        loading.setGravity(Gravity.CENTER);
        keyboardArea.addView(loading, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(keyHeight * 4)));
        CandidateTaskExecutor.executeIfRunning(candidateExecutor, () -> {
            List<Dictionary.Entry> found = "u".equals(requestedMode)
                    ? userDictionarySnapshot.lookup(code)
                    : dictionarySnapshot == null ? new ArrayList<>()
                    : dictionarySnapshot.lookup(requestedMode, lookupCode, queryFreq);
            List<Dictionary.Entry> singles = firstCut > 0 && firstCut < code.length()
                    && dictionarySnapshot != null
                    ? dictionarySnapshot.singleChars(code.substring(0, firstCut), queryFreq)
                    : new ArrayList<>();
            final List<Dictionary.Entry> hits = found;
            final List<Dictionary.Entry> rawSingles = singles;
            uiHandler.post(() -> {
                if (requestId != candidateRequestId.get() || page != PAGE_MORE
                        || !code.equals(composing.toString()) || !requestedMode.equals(mode)
                        || sensitiveField) return;
                List<Dictionary.Entry> filteredHits = new ArrayList<>(filterRareCandidates(hits));
                java.util.Map<String, Integer> candidateCuts = new java.util.HashMap<>();
                if (firstCut > 0 && firstCut < code.length()) {
                    List<Dictionary.Entry> filteredSingles = filterRareCandidates(rawSingles);
                    java.util.LinkedHashMap<String, Dictionary.Entry> merged = new java.util.LinkedHashMap<>();
                    if (chaining) {
                        for (Dictionary.Entry e : filteredSingles) {
                            if (!merged.containsKey(e.word)) {
                                merged.put(e.word, e);
                                candidateCuts.put(e.word, firstCut);
                            }
                        }
                    }
                    for (Dictionary.Entry e : filteredHits) merged.putIfAbsent(e.word, e);
                    if (!chaining) {
                        for (Dictionary.Entry e : filteredSingles) {
                            if (!merged.containsKey(e.word)) {
                                merged.put(e.word, e);
                                candidateCuts.put(e.word, firstCut);
                            }
                        }
                    }
                    filteredHits = new ArrayList<>(merged.values());
                }
                renderMorePage(filteredHits, candidateCuts);
            });
        });
    }

    private void renderMorePage(List<Dictionary.Entry> hits,
                                java.util.Map<String, Integer> candidateCuts) {
        lastMoreHits = hits;
        lastMoreCuts = candidateCuts;
        moreHitsReady = true;
        keyboardArea.removeAllViews();
        final int pageSize = 16;
        int pageCount = Math.max(1, (hits.size() + pageSize - 1) / pageSize);
        morePageCount = pageCount;
        morePageIndex = Math.max(0, Math.min(morePageIndex, pageCount - 1));
        int from = morePageIndex * pageSize;
        int to = Math.min(hits.size(), from + pageSize);
        ScrollView sv = new ScrollView(this);
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        LinearLayout row = null;
        for (int i = from; i < to; i++) {
            int local = i - from;
            if (local % 4 == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setPadding(sidePad(), 0, sidePad(), 0);
                row.setGravity(Gravity.CENTER_VERTICAL);
                grid.addView(row, new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, dp(keyHeight)));
            }
            Dictionary.Entry entry = hits.get(i);
            final String w = entry.word;
            final int pos = i;
            final int commitCut = candidateCuts.containsKey(w) ? candidateCuts.get(w) : 0;
            TextView b = key(w + (entry.rare ? " ·" : ""), null, 1, v -> {
                page = PAGE_KEY;
                buildKeyboard();
                commit(w, commitCut, pos);
            });
            b.setContentDescription(entry.rare ? w + "，生僻字" : w);
            b.setTextSize(20);
            styleMoreCandidateCell(b);
            row.addView(b);
        }
        if (row != null && (to - from) % 4 != 0) {
            for (int i = (to - from) % 4; i < 4; i++) row.addView(spacer(1));
        }
        sv.addView(grid);
        keyboardArea.addView(sv, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(keyHeight * 4)));
        LinearLayout nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.HORIZONTAL);
        nav.setGravity(Gravity.CENTER);
        TextView prev = key("上一页", null, 1, v -> {
            if (morePageIndex > 0 && moreHitsReady) {
                morePageIndex--;
                renderMorePage(lastMoreHits, lastMoreCuts);
            }
        });
        prev.setEnabled(morePageIndex > 0);
        TextView status = new TextView(this);
        status.setText((morePageIndex + 1) + " / " + pageCount
                + "（共 " + hits.size() + " 个）");
        status.setTextSize(13);
        status.setTextColor(cText);
        status.setGravity(Gravity.CENTER);
        TextView next = key("下一页", null, 1, v -> {
            if (morePageIndex + 1 < pageCount && moreHitsReady) {
                morePageIndex++;
                renderMorePage(lastMoreHits, lastMoreCuts);
            }
        });
        next.setEnabled(morePageIndex + 1 < pageCount);
        nav.addView(prev, new LinearLayout.LayoutParams(0, dp(keyHeight), 1));
        nav.addView(status, new LinearLayout.LayoutParams(0, dp(keyHeight), 1));
        nav.addView(next, new LinearLayout.LayoutParams(0, dp(keyHeight), 1));
        keyboardArea.addView(nav);
    }

    private void splitWord() {
        List<Dictionary.Entry> hits = "u".equals(mode) ? uDict.lookup(composing.toString())
                : dict.lookup(mode, queryCode(composing.toString()), freqModel());
        hits = filterRareCandidates(hits);
        if (!hits.isEmpty()) commit(hits.get(0).word);
        else {
            composing.setLength(0);
            updateCandidates();
        }
    }

    private void onInput(String code) {
        if ("wubi".equals(mode) && composing.length() >= 4) return;
        if ("pinyin9".equals(mode) && composing.length() >= 16) return;
        if ("english9".equals(mode) && composing.length() >= 24) return;
        associationRequestId.incrementAndGet();
        associating = false;
        assocBase = "";
        assocSteps = 0;
        composing.append(code);
        selectedPinyinSplit = "";
        morePageIndex = 0;
        // 又敲了新数字：拼音组合重来，回到最可能的那个
        t9Combo = "";
        t9ComboIdx = -1;
        updateCandidates();
    }

    /** 中文输入时空格优先提交首候选；无码或无候选时插入空格。 */
    private void commitFirstOrSpace() {
        List<Dictionary.Entry> hits = new ArrayList<>();
        if (composing.length() > 0 && !english) {
            hits = "u".equals(mode) ? uDict.lookup(composing.toString())
                    : dict.lookup(mode, queryCode(composing.toString()), freqModel());
            hits = filterRareCandidates(hits);
        }
        InputCommitPolicy.Action action = InputCommitPolicy.forSpace(
                english, composing.length() > 0, !hits.isEmpty());
        if (action == InputCommitPolicy.Action.COMMIT_FIRST_CANDIDATE) {
            commit(hits.get(0).word);
        } else {
            commit(" ");
        }
    }

    private void backspace() {
        InputConnection ic = getCurrentInputConnection();
        if (associating) {
            associationRequestId.incrementAndGet();
            associating = false;
            assocBase = "";
            assocSteps = 0;
            updateCandidates();
            return;
        }
        if (english && englishComposing.length() > 0) {
            englishComposing.deleteCharAt(englishComposing.length() - 1);
            updateCandidates();
        } else if (composing.length() > 0) {
            composing.deleteCharAt(composing.length() - 1);
            selectedPinyinSplit = "";
            morePageIndex = 0;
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
            // 逐字消费首音节后，同步把用户选中的切分移动到剩余编码上。
            if (selectedPinyinSplit != null && selectedPinyinSplit.length() > cut
                    && selectedPinyinSplit.charAt(cut) == '\'') {
                selectedPinyinSplit = selectedPinyinSplit.substring(cut + 1);
            } else {
                selectedPinyinSplit = "";
            }
        } else {
            composing.setLength(0);
            selectedPinyinSplit = "";
        }
        boolean more = composing.length() > 0;
        associating = false;
        assocBase = "";
        assocChain = "";
        learnCommit(text);
        // 拼音逐字上屏 → 攒成一个词收进用户词库（下次能整词打出来）
        if (!"u".equals(mode)) learnNewWord(text, sylCode);
        if (isChineseWord(text)) {
            bumpFreq(text, pos);
            if (more) {
                // 还有编码没选完：直接铺下一音节的候选，不打断
                updateCandidates();
            } else if (!"u".equals(mode)) {
                assocChain = text;
                showAssociation(text);
            } else {
                updateCandidates();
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
        for (int i = 0; i < s.length();) {
            int cp = s.codePointAt(i);
            if (Character.UnicodeScript.of(cp) != Character.UnicodeScript.HAN) return false;
            i += Character.charCount(cp);
        }
        return true;
    }

    /** 上屏汉字后的联想查询放到后台；过期结果不能覆盖后续输入状态。 */
    private void showAssociation(String base) {
        assocSteps = 0;
        final long requestId = associationRequestId.incrementAndGet();
        final Dictionary dictionarySnapshot = dict;
        int ctxLen = Math.min(4, wordLearnChars.length());
        final String context = ctxLen >= 2
                ? wordLearnChars.substring(wordLearnChars.length() - ctxLen) : "";
        final Dictionary.Freq queryFreq = snapshotFreqModel();
        candidateRow.removeAllViews();
        TextView loading = new TextView(this);
        loading.setText("联想中…");
        loading.setTextSize(12);
        loading.setTextColor(adjustAlpha(cText, 0.55f));
        loading.setGravity(Gravity.CENTER_VERTICAL);
        loading.setPadding(dp(10), 0, dp(8), 0);
        candidateRow.addView(loading, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT));
        CandidateTaskExecutor.executeIfRunning(candidateExecutor, () -> {
            List<String> words = new ArrayList<>();
            if (dictionarySnapshot != null) {
                if (!context.isEmpty()) words = dictionarySnapshot.associate(context, queryFreq);
                if (words.isEmpty()) words = dictionarySnapshot.associate(base, queryFreq);
            }
            final List<String> result = words;
            uiHandler.post(() -> {
                if (requestId != associationRequestId.get() || page != PAGE_KEY
                        || !composing.toString().isEmpty() || !base.equals(assocChain)
                        || sensitiveField) return;
                if (result.isEmpty()) {
                    associating = false;
                    assocBase = "";
                    updateCandidates();
                } else {
                    renderAssociation(base, result);
                }
            });
        });
    }

    /** 异步候选查询用的只读快照，实现在 FreqTracker。 */
    private Dictionary.Freq snapshotFreqModel() {
        return freqTracker.snapshot();
    }

    private void renderAssociation(String base, List<String> words) {
        associating = true;
        assocBase = base;
        // 明确标出联想状态；点击状态胶囊可立即退出联想。
        showCode("联想 · 点击退出");
        if (composingView != null) {
            composingView.setOnClickListener(v -> exitAssociation());
            composingView.setContentDescription("当前为联想模式，点击退出联想");
        }
        candidateRow.removeAllViews();
        for (int i = 0; i < words.size(); i++) {
            String w = words.get(i);
            final int pos = i;
            TextView tv = new TextView(this);
            tv.setText(w);
            tv.setTextSize(20);
            tv.setTextColor(Color.BLACK);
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
        // 下一轮联想在后台执行，过期结果不覆盖后续输入。
        final long requestId = associationRequestId.incrementAndGet();
        final String chain = assocChain;
        final Dictionary dictionarySnapshot = dict;
        final Dictionary.Freq queryFreq = snapshotFreqModel();
        candidateRow.removeAllViews();
        TextView loading = new TextView(this);
        loading.setText("联想中…");
        loading.setTextSize(12);
        loading.setTextColor(adjustAlpha(cText, 0.55f));
        loading.setGravity(Gravity.CENTER_VERTICAL);
        loading.setPadding(dp(10), 0, dp(8), 0);
        candidateRow.addView(loading, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT));
        CandidateTaskExecutor.executeIfRunning(candidateExecutor, () -> {
            List<String> next = dictionarySnapshot == null
                    ? new ArrayList<>() : dictionarySnapshot.associate(chain, queryFreq);
            if (next.isEmpty() && dictionarySnapshot != null) {
                next = dictionarySnapshot.associate(w, queryFreq);
            }
            final List<String> result = next;
            uiHandler.post(() -> {
                if (requestId != associationRequestId.get() || !associating
                        || !chain.equals(assocChain) || page != PAGE_KEY || sensitiveField) return;
                if (result.isEmpty()) {
                    associating = false;
                    assocBase = "";
                    updateCandidates();
                } else {
                    renderAssociation(w, result);
                }
            });
        });
    }

    private void enter() {
        if (english && englishComposing.length() > 0) {
            commitEnglishWord(englishComposing.toString(), false);
        }
        InputConnection ic = getCurrentInputConnection();
        InputCommitPolicy.Action action = InputCommitPolicy.forEnter(composing.length() > 0);
        if (action == InputCommitPolicy.Action.COMMIT_RAW_COMPOSING) {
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
            case PAGE_CLIP: return "剪贴板 " + clipStore.history.size() + "/" + ClipStore.CLIP_LIMIT;
            case PAGE_PANEL: return "设置";
            case PAGE_IME: return "输入方式";
            case PAGE_EMOJI: return "表情 · " + emojiTabs[emojiTab];
            case PAGE_PHRASE: return "常用语";
            case PAGE_SKIN: return "皮肤";
            case PAGE_LAYOUT: return "主题布局";
            case PAGE_ABOUT: return "关于";
            default: return "";
        }
    }

    private void updateCandidates() {
        try {
            updateCandidatesSafely();
        } catch (RuntimeException error) {
            // 候选计算/渲染是高频路径，单次词库或视图异常不能让整个 IME 崩溃。
            android.util.Log.e("MyIME", "候选更新失败", error);
            try {
                if (candidateRow != null) candidateRow.removeAllViews();
                showCode(composing.length() > 0 ? codeLabel(composing.toString()) : null);
                if (candidateRow != null) {
                    TextView fallback = new TextView(this);
                    fallback.setText("候选暂不可用");
                    fallback.setGravity(Gravity.CENTER_VERTICAL);
                    fallback.setTextSize(13);
                    candidateRow.addView(fallback);
                }
                refreshHeader();
            } catch (RuntimeException renderError) {
                android.util.Log.e("MyIME", "候选故障兜底渲染失败", renderError);
            }
        }
    }

    private void updateCandidatesSafely() {
        if (sensitiveField) {
            // 密码/敏感框不显示编码、候选或联想，避免旁观者从键盘区域看到输入内容。
            candidateRow.removeAllViews();
            showCode(null);
            refreshHeader();
            return;
        }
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
            showCode(null);
            refreshHeader();
            return;
        }
        String code = composing.toString();
        candidateRow.removeAllViews();
        if (english) {
            showCode(englishComposing.length() == 0 ? null : englishComposing.toString());
            queryStatusView.setVisibility(View.GONE);
            showEnglishCandidates();
            refreshHeader();
            return;
        }
        if (code.isEmpty()) {
            showCode(null);
            queryStatusView.setVisibility(View.GONE);
            refreshHeader();
            return;
        }
        // 词库尚未就绪时仍可正常输入；候选区明确显示加载/失败状态。
        showCode(codeLabel(code));
        if (!dictReady) showDictionaryStatus();
        else candidateView(code);
        refreshHeader();
    }

    private void showDictionaryStatus() {
        TextView status = new TextView(this);
        status.setText(dictFailed ? "词库加载失败，仍可输入英文/符号" : "词库加载中…");
        status.setTextSize(12);
        status.setTextColor(adjustAlpha(cText, 0.72f));
        status.setGravity(Gravity.CENTER_VERTICAL);
        status.setPadding(dp(10), 0, dp(8), 0);
        candidateRow.addView(status, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT));
        if (dictFailed) {
            TextView retry = new TextView(this);
            retry.setText("重试");
            retry.setTextSize(12);
            retry.setTextColor(cAccent);
            retry.setGravity(Gravity.CENTER);
            retry.setPadding(dp(10), 0, dp(12), 0);
            retry.setContentDescription("重新加载词库");
            retry.setOnClickListener(v -> {
                if (dictLoading) return;
                dictFailed = false;
                startDictLoad();
                updateCandidates();
            });
            candidateRow.addView(retry, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT));
        }
    }

    /** 查词用的编码：双拼必须还原成全拼，其余原样。 */
    private String queryCode(String code) {
        return "shuangpin".equals(mode) ? ShuangPin.toPinyin(code) : code;
    }

    /** 编码胶囊里显示什么：笔画转符号，双拼显示还原后的全拼，其余原样。 */
    private String codeLabel(String code) {
        if ("stroke".equals(mode)) return prettyCode(code);
        if ("u".equals(mode)) return "U 拆字  " + code;
        if ("shuangpin".equals(mode)) return ShuangPin.toPinyin(code);
        if ("pinyin9".equals(mode)) return t9Label(code);
        return code;
    }

    /** 九键索引只能在专用后台线程构建，主线程只读取已完成的索引。 */
    private void scheduleModeIndexWarm() {
        if (!dictReady || !"pinyin9".equals(mode) || t9WarmQueued) return;
        final Dictionary snapshot = dict;
        if (snapshot == null) return;
        t9WarmQueued = true;
        final long requestId = dictionaryWarmRequestId.incrementAndGet();
        try {
            dictionaryWarmExecutor.execute(() -> {
                try {
                    snapshot.warm("pinyin9");
                } catch (RuntimeException | OutOfMemoryError error) {
                    android.util.Log.e("MyIME", "九键索引预热失败", error);
                } finally {
                    if (requestId == dictionaryWarmRequestId.get()) {
                        t9WarmQueued = false;
                        uiHandler.post(() -> {
                            if (requestId != dictionaryWarmRequestId.get()) return;
                            if (dictReady && snapshot == dict && "pinyin9".equals(mode)
                                    && page == PAGE_KEY && composing.length() > 0) {
                                updateCandidates();
                            }
                        });
                    }
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException ignored) {
            if (requestId == dictionaryWarmRequestId.get()) t9WarmQueued = false;
        }
    }

    /** 九键的胶囊显示拼音而不是数字：333 → de；有多个组合时尾巴带个 ▸ 提示能点。 */
    private String t9Label(String digits) {
        List<String> combos = dict.t9CombosIfReady(digits);
        if (combos.isEmpty()) return digits;
        String cur = t9Combo.isEmpty() ? combos.get(0) : t9Combo;
        return combos.size() > 1 ? cur + " ▸" : cur;
    }

    /** 点胶囊：在合法的拼音组合之间轮换（de → fen → …），候选跟着换。 */
    private void cycleT9Combo() {
        List<String> combos = dict.t9Combos(composing.toString());
        if (combos.isEmpty()) return;
        // 第一次点击应切到下一个组合，而不是再次选中默认组合。
        int current = combos.indexOf(t9Combo);
        if (current < 0) current = 0;
        t9ComboIdx = (current + 1) % combos.size();
        t9Combo = combos.get(t9ComboIdx);
        updateCandidates();
    }

    /** 退出联想并回到正常候选输入状态。 */
    private void exitAssociation() {
        associating = false;
        assocBase = "";
        assocChain = "";
        assocSteps = 0;
        showCode("");
        updateCandidates();
    }

    /** 更新独立编码胶囊；显隐和顶部高度由 refreshHeader 统一管理。 */
    private void showCode(String text) {
        if (composingView == null) return;
        composingView.setText(text == null ? "" : text);
        // 联想与九键共用同一个编码胶囊；每次状态切换都重设交互，
        // 避免退出联想后残留「点击退出」监听，导致九键无法切换拼音组合。
        if (associating) {
            composingView.setOnClickListener(v -> exitAssociation());
            composingView.setContentDescription("当前为联想模式，点击退出联想");
            composingView.setClickable(true);
        } else if ("pinyin9".equals(mode) && composing.length() > 0) {
            composingView.setOnClickListener(v -> cycleT9Combo());
            composingView.setContentDescription("当前拼音组合：" + t9Label(composing.toString())
                    + "，点击切换拼音组合");
            composingView.setClickable(true);
        } else {
            composingView.setOnClickListener(null);
            composingView.setContentDescription(text == null ? "" : text);
            composingView.setClickable(false);
        }
    }

    /** 取消上一轮候选查询，并从单线程执行器队列移除尚未开始的旧任务。 */
    private void cancelActiveCandidateTask() {
        Future<?> task = activeCandidateTask;
        activeCandidateTask = null;
        CandidateTaskExecutor.cancelAndPurge(candidateExecutor, task);
    }

    /** 按编码铺候选词。词库查询在后台执行，只有最新编码的结果允许回到 UI。 */
    private void candidateView(String code) {
        final long requestId = candidateRequestId.incrementAndGet();
        final String requestedMode = mode;
        final String requestedT9Combo = t9Combo;
        final int firstCut = "pinyin".equals(requestedMode)
                ? selectedPinyinFirstCut(code) : 0;
        final boolean useUserDictionary = "u".equals(requestedMode);
        final Dictionary dictionarySnapshot = dict;
        final UModeDictionary userDictionarySnapshot = uDict;
        // 词频模型从主线程 HashMap 复制成只读快照，后台查询不直接访问可变 UI 状态。
        final Dictionary.Freq queryFreq = snapshotFreqModel();
        if (dictionarySnapshot == null || (!useUserDictionary && !dictReady)) {
            showDictionaryStatus();
            return;
        }
        cancelActiveCandidateTask();
        activeCandidateTask = CandidateTaskExecutor.submitIfRunning(candidateExecutor, () -> {
            // 查询计划在 CandidateQuery：只碰快照，不读可变 UI 状态。
            final CandidateQuery.Result result = CandidateQuery.lookup(dictionarySnapshot,
                    userDictionarySnapshot, requestedMode, code, requestedT9Combo,
                    firstCut, queryFreq);
            uiHandler.post(() -> {
                if (requestId != candidateRequestId.get()
                        || page != PAGE_KEY
                        || !code.equals(composing.toString())
                        || !requestedMode.equals(mode)
                        || associating || sensitiveField) return;
                if (queryStatusView != null) queryStatusView.setVisibility(View.GONE);
                renderCandidateView(code, result.hits, result.singles);
            });
        });
        if (queryStatusView != null) queryStatusView.setVisibility(View.VISIBLE);
    }

    private void renderCandidateView(String code, List<Dictionary.Entry> hits,
                                     List<Dictionary.Entry> rawSingles) {
        hits = filterRareCandidates(hits);
        // 九键里手动选过拼音组合（点胶囊切换）：按那个组合出词
        if ("pinyin9".equals(mode) && !t9Combo.isEmpty()) {
            List<Dictionary.Entry> comboHits = filterRareCandidates(
                    dict.lookup("pinyin", t9Combo.replace(" ", ""), freqModel()));
            if (!comboHits.isEmpty()) hits = comboHits;
        }
        // 候选行是横向滚动：上一轮滚到右边后，这一轮新的第一候选会被裁在左边看不见，
        // 所以每次重建都滚回开头，保证"第一个就是第一候选"。
        if (candidateBarView != null) candidateBarView.scrollTo(0, 0);
        // 编码已在独立胶囊显示；候选行只放候选词，首选词从最左侧开始。
        // 拼音「逐字选择」：整串候选再长也可能是「化石」这种半截词，想写「优化师」就选不出来。
        // 所以按音节切开，把第一音节的单字补在后面，选一个只吃掉这一段字母，剩下的继续选。
        int cut = 0;
        List<Dictionary.Entry> singles = null;
        if ("pinyin".equals(mode) && code.length() >= 2) {
            cut = selectedPinyinFirstCut(code);
            if (cut > 0 && cut < code.length()) {
                singles = filterRareCandidates(rawSingles == null
                        ? java.util.Collections.emptyList() : rawSingles);
                if (singles.isEmpty()) singles = null;
            }
        }
        // 装配顺序与去重在 CandidateAssembler（纯逻辑，有单测盯住）。
        boolean chaining = wordLearnChars.length() > 0;
        List<Dictionary.Entry> show = CandidateAssembler.assemble(hits, singles, chaining);
        // 词库还在后台解析：给一句话说明，而不是让候选栏空着像坏了
        if (show.isEmpty() && !dictReady) {
            TextView waiting = new TextView(this);
            waiting.setText(dictLoading ? "词库加载中…" : (dictFailed ? "词库加载失败 · 点击重试" : "词库加载中…"));
            waiting.setTextSize(14);
            waiting.setContentDescription(dictFailed ? "词库加载失败，点击重试" : "词库加载中");
            waiting.setClickable(dictFailed);
            if (dictFailed) {
                waiting.setOnClickListener(v -> {
                    if (dictLoading || dictReady) return;
                    dictFailed = false;
                    waiting.setText("正在重新加载…");
                    waiting.setClickable(false);
                    startDictLoad();
                });
            }
            waiting.setTextColor(Color.BLACK);
            waiting.setGravity(Gravity.CENTER_VERTICAL);
            waiting.setAlpha(0.75f);
            waiting.setPadding(dp(11), 0, dp(11), 0);
            candidateRow.addView(waiting, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.MATCH_PARENT));
            return;
        }
        // 主输入态只展示前 10 个候选；其余结果通过右侧「更多」分页查看。
        List<Dictionary.Entry> firstScreen = Dictionary.firstScreenCandidates(show);
        for (int i = 0; i < firstScreen.size(); i++) {
            Dictionary.Entry e = firstScreen.get(i);
            TextView tv = new TextView(this);
            tv.setText(e.rare ? e.word + " ·" : e.word);
            tv.setContentDescription(e.rare ? e.word + "，生僻字" : e.word);
            tv.setTextSize(i == 0 ? 22 : 20);
            styleCandidateText(tv, i == 0);
            if (i == 0) tv.setTypeface(null, android.graphics.Typeface.BOLD);
            tv.setGravity(Gravity.CENTER);
            tv.setMinWidth(dp(44));
            tv.setPadding(dp(10), 0, dp(10), 0);
            // 单字候选：只吃掉这个音节的字母；整词候选：整串清掉
            final int cutFor = (singles != null && e.word.codePointCount(0, e.word.length()) == 1
                    && CandidateAssembler.contains(singles, e)) ? cut : 0;
            // 带上位置：挑得越靠后，说明排序越不准，这个词提权越多
            final int pos = i;
            tv.setOnClickListener(v -> commit(e.word, cutFor, pos));
            tv.setOnLongClickListener(v -> {
                downrankCandidate(e.word);
                return true;
            });
            candidateRow.addView(tv, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.MATCH_PARENT));
        }
        if (candidateBarView != null) {
            candidateBarView.post(() -> candidateBarView.scrollTo(0, 0));
        }
    }

    /** 默认隐藏生僻字；开启后按词库排序显示。 */
    private List<Dictionary.Entry> filterRareCandidates(List<Dictionary.Entry> source) {
        boolean showRare = prefs == null || prefs.getBoolean(SHOW_RARE_KEY, false);
        return Dictionary.filterRareCandidates(source, showRare);
    }

    /** 打开音节切分选择：列出词库中确实存在的完整切分，不替用户自动决定。 */
    private void openPinyinSplitPicker() {
        String code = composing.toString();
        List<String> options = PinyinSplit.options(code,
                syllable -> !dict.singleChars(syllable).isEmpty());
        if (options.size() < 2) {
            Toast.makeText(this, "当前编码没有多个可选的完整音节切分", Toast.LENGTH_SHORT).show();
            return;
        }
        String[] labels = new String[options.size()];
        for (int i = 0; i < options.size(); i++) labels[i] = options.get(i).replace("'", " · ");
        int checked = options.indexOf(selectedPinyinSplit);
        new AlertDialog.Builder(this)
                .setTitle("选择拼音音节切分")
                .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                    selectedPinyinSplit = options.get(which);
                    morePageIndex = 0;
                    dialog.dismiss();
                    updateCandidates();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    /** 递归枚举词库中存在的单字音节切分；枚举逻辑在 PinyinSplit（纯逻辑，有单测）。 */
    private List<String> pinyinSplitOptions(String code) {
        return PinyinSplit.options(code, syllable -> !dict.singleChars(syllable).isEmpty());
    }

    /** 只有用户明确选择多音节切分时才启用逐字候选。 */
    private int selectedPinyinFirstCut(String code) {
        return PinyinSplit.firstCut(selectedPinyinSplit, code);
    }

    /** 顶部那一行到底显示哪一个：工具栏 / 候选栏 / 面板标题。 */
    private void refreshHeader() {
        if (headerBox == null) return;
        boolean keyPage = page == PAGE_KEY;
        boolean typing = !english && composing.length() > 0;
        boolean showCandidates = keyPage && (associating || typing);
        boolean showCodeCapsule = keyPage && ((typing && !associating) || associating);

        // 输入时工具栏收起，候选行成为主角；右侧只保留一个「更多」入口。
        if (pinyinExactButton != null) {
            pinyinExactButton.setVisibility(showCandidates && typing && "pinyin".equals(mode)
                    ? View.VISIBLE : View.GONE);
        }
        if (candidateMoreButton != null) {
            if (showCandidates && associating) {
                candidateMoreButton.setText("×");
                candidateMoreButton.setContentDescription("关闭当前联想词");
            } else {
                candidateMoreButton.setText(showCandidates ? "⋯" : "⌄");
                candidateMoreButton.setContentDescription(showCandidates ? "打开更多候选" : "收起键盘");
            }
        }
        // 头部固定占「工具栏总高」，输入时内部按 1/3 编码 + 2/3 候选排布。
        LinearLayout.LayoutParams headerLp =
                (LinearLayout.LayoutParams) headerBox.getLayoutParams();
        int wantedHeight = dp(headerTotalDp());
        if (headerLp.height != wantedHeight) {
            headerLp.height = wantedHeight;
            headerBox.setLayoutParams(headerLp);
        }

        toolbarBar.setVisibility(showCandidates ? View.GONE : (keyPage ? View.VISIBLE : View.GONE));
        candidateBarWrap.setVisibility(showCandidates ? View.VISIBLE
                : (keyPage ? View.INVISIBLE : View.GONE));
        if (queryStatusView != null && !typing) queryStatusView.setVisibility(View.GONE);
        composingView.setVisibility(showCodeCapsule ? View.VISIBLE
                : (keyPage ? View.INVISIBLE : View.GONE));
        titleBar.setVisibility(keyPage ? View.GONE : View.VISIBLE);
    }

    // ---------------- 用户动态词频 ----------------

    /** 词库排序用的实时「打字习惯」视图，实现在 FreqTracker。 */
    private Dictionary.Freq freqModel() {
        return freqTracker.model();
    }

    private void loadDownrankedWords() {
        freqTracker.loadDownranked();
    }

    private void downrankCandidate(String word) {
        if (word == null || word.isEmpty()) return;
        freqTracker.downrank(word);
        Toast.makeText(this, "已降低「" + word + "」的候选优先级", Toast.LENGTH_SHORT).show();
        updateCandidates();
    }

    private void loadUserFreq() {
        freqTracker.load();
    }

    /** 写盘交给 FreqTracker；键盘收起时由 onFinishInput 调 flushIfDirty。 */
    private void saveUserFreq() {
        freqTracker.flush();
    }

    /** 记录一次实际上屏；每次选择只计一次学习事件，不按候选位置人为放大词频。 */
    private void bumpFreq(String word, int pos) {
        if (sensitiveField || !isChineseWord(word)) return;
        // 整词和组成它的每个汉字分别学习。否则用户一直通过「你好」「我们」等词组
        // 输入某个常用字时，单字候选永远得不到词频，学习排序看起来就像失效。
        freqTracker.bump(word);
        if (word.codePointCount(0, word.length()) > 1) {
            for (int offset = 0; offset < word.length();) {
                int cp = word.codePointAt(offset);
                freqTracker.bump(new String(Character.toChars(cp)));
                offset += Character.charCount(cp);
            }
        }
    }

    private void bumpFreq(String word) {
        bumpFreq(word, -1);
    }

    // ---------------- 剪贴板 ----------------

    private void loadClipHistory() {
        clipStore.load();
    }

    private void saveClipHistory() {
        clipStore.save();
    }

    private void captureClip() {
        if (sensitiveField || clipboard == null) return;
        try {
            android.content.ClipData clip = clipboard.getPrimaryClip();
            if (clip == null || clip.getItemCount() == 0) return;
            CharSequence text = clip.getItemAt(0).getText();
            if (text == null) return;
            String s = text.toString().trim();
            if (s.isEmpty() || s.length() > 500) return;
            clipStore.capture(s);
            if (page == PAGE_CLIP) buildKeyboard();
        } catch (SecurityException | IllegalStateException ignored) {
            // Android 10+ 后台读剪贴板受限；输入法弹出时会再抓一次
        }
    }
}
