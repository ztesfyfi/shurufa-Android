# -*- coding: utf-8 -*-
"""已弃用的旧版工作区生成器。正式构建请使用 gen_pinyin.py / gen_stroke.py / gen_wubi.py。\n\n此脚本依赖仓库外部的旧词库文件，来源与授权未完整核实，不得用于正式发行词库生成。\n\n旧版说明：把现有 RIME 词库转成自研输入法用的 TSV（编码 TAB 词条 TAB 权重）。

输入：
  ../rime-config/sogou_common.dict.yaml   32,877 条词组
  ../词库工具/拼音表.tsv                    单字 + 词组拼音表
  ./stroke_source.dict.yaml                 官方笔画词典（rime/rime-stroke）
输出：
  app/src/main/assets/pinyin_words.tsv
  app/src/main/assets/stroke_words.tsv
"""
import os
import re
from collections import Counter

try:
    from pypinyin import lazy_pinyin
except ImportError:
    lazy_pinyin = None

try:
    from extra_words import CATEGORIES, PINYIN_OVERRIDE
except ImportError:
    CATEGORIES, PINYIN_OVERRIDE = [], {}

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
WS = os.path.dirname(ROOT)
ASSETS = os.path.join(ROOT, 'app', 'src', 'main', 'assets')
os.makedirs(ASSETS, exist_ok=True)

# 常用词补充：源词表里缺了「什么」这类高频词，这里手动补齐。
# 拼音由 pypinyin 生成；没装 pypinyin 时跳过，不影响其它词库。
COMMON_WORDS = """
什么 什么样 什么时候 什么地方 为什么 怎么办 怎么样 怎么回事 什么情况 什么意思
这么 那么 怎样 哪里 哪儿 哪个 哪些 多少 几个 这些 那些 这个 那个 这里 那里 这样 那样
一下 一些 一点 一定 一直 一起 一样 一般 一边 一切 一共 一会 一块 别的 其他 另外 其中
之后 之前 之间 以后 以前 以上 以下 现在 刚才 马上 立刻 立即 已经 曾经 正在 将来 未来
今天 明天 昨天 后天 前天 早上 上午 中午 下午 晚上 半夜 周末 星期 月份 年份 时候
可以 可能 应该 必须 需要 想要 打算 准备 决定 同意 反对 参加 出发 到达 回来 回去 出去
进来 上去 下来 起来 过来 过去 开始 结束 完成 继续 停止 帮忙 帮助 谢谢 感谢 对不起
没关系 没问题 不客气 请问 麻烦 告诉 记得 忘记 喜欢 讨厌 希望 害怕 担心 相信 怀疑 认为
觉得 知道 明白 理解 注意 小心 放心 努力 加油 休息 睡觉 起床 吃饭 喝水 上班 下班 开会
加班 出差 请假 旅游 购物 付款 转账 收到 发送 回复 转发 分享 下载 上传 安装 卸载 更新
删除 保存 复制 粘贴 时间 地方 东西 事情 问题 办法 方法 原因 结果 目的 意思 感觉 想法
意见 建议 计划 情况 状态 关系 影响 作用 价值 价格 费用 工资 收入 支出 账单 发票 合同
文件 资料 数据 信息 消息 新闻 文章 标题 内容 图片 照片 视频 音乐 电影 游戏 软件 硬件
系统 版本 功能 设置 账号 密码 网络 信号 电池 屏幕 键盘 输入法 手机 电脑 平板 耳机 充电器
朋友 同事 老板 领导 员工 客户 老师 学生 同学 家长 孩子 父母 爸爸 妈妈 哥哥 姐姐 弟弟
妹妹 家人 亲戚 医生 护士 司机 警察 服务员 快递 外卖 公司 单位 学校 医院 银行 超市 商场
饭店 餐厅 酒店 机场 车站 地铁 公交 出租车 停车场 加油站 图书馆 公园 广场 小区 房间 办公室
会议室 洗手间 厨房 卧室 阳台 门口 路上 家里 外面 里面 上面 下面 前面 后面 左边 右边 旁边
中间 附近 对面 天气 心情 身体 健康 感冒 发烧 头疼 药 饭 菜 水果 咖啡 茶 早餐 午餐 晚餐 零食
因为 所以 但是 而且 如果 虽然 然后 还是 还有 只是 只有 不过 或者 并且 否则 即使 无论 不管
除了 关于 对于 根据 按照 通过 由于 因此 于是 总之 例如 比如 其实 当然 确实 好像 大概 也许
非常 特别 比较 有点 稍微 更加 越来越 你好 您好 再见 拜拜 晚安 早安 辛苦了 好久不见 保重
恭喜 生日快乐 新年快乐 好的 不行 知道了 明白了 收到了 稍等 我在忙 开会中 稍后回复 请稍等
麻烦你了 抱歉 不好意思 微信 支付宝 淘宝 京东 抖音 微博 邮件 短信 电话 语音 会议 链接
二维码 付款码 一点 有空 方便 重要 简单 复杂 便宜 贵 快 慢 好看 漂亮 可爱 厉害 专业 靠谱
""".split()

# 聊天/短语联想专用的高频组合
EXTRA_PHRASES = """
什么时候 什么样子 什么地方 什么意思 什么情况 为什么呀 怎么办啊 没问题 不好意思
谢谢你 谢谢您 麻烦你 辛苦了 收到啦 好的呀 可以呀 在哪 在吗 在忙 稍等哈 马上到
""".split()

# 聊天高频单字：让「嗯」这类字按第一笔就能出现在候选前排
CHAT_CHARS = set("嗯哦啊吧呢吗嘛哈嘿唉哎嗨噢哇呀哟喔呗咯嘞咯咦啧哼嘘呸嗷唔")
TOP_CHAT = set("嗯")  # 用户点名的高频字，默认置顶


def pinyin_rows():
    rows = {}
    freq = common_chars()
    # 极常用字单独加权，保证「你 / 我 / 的 / 是」等排在同音字最前
    top = set("你我他的在不是了有和人这中大为上个国以要时来用们到会说地也子就得那下出能可自之年过小")
    # 单字优先：按搜狗词频加权，常用字（你/我/中）排在生僻字前面
    path = os.path.join(WS, '词库工具', '拼音表.tsv')
    for line in open(path, encoding='utf-8'):
        line = line.strip()
        if not line or line.startswith('#'):
            continue
        p = line.split('\t')
        if len(p) < 2:
            continue
        word, code = p[0], p[1].replace(' ', '').lower()
        if len(word) == 1 and re.fullmatch(r'[a-z]+', code):
            weight = 1000 + min(freq.get(word, 0), 1000)
            if word in top:
                weight += 3000
            if word in CHAT_CHARS:
                weight += 2000
            if word in TOP_CHAT:
                weight += 12000
            rows.setdefault(code + '\t' + word, weight)

    # 词组：搜狗补充词库
    lines = open(os.path.join(WS, 'rime-config', 'sogou_common.dict.yaml'),
                 encoding='utf-8').read().splitlines()
    start = next((i for i, l in enumerate(lines) if l.strip() == '...'), 0) + 1
    for line in lines[start:]:
        p = line.split('\t')
        if len(p) < 2:
            continue
        word, code = p[0], p[1].replace(' ', '').lower()
        weight = int(p[2]) if len(p) > 2 and p[2].strip().isdigit() else 100
        if re.fullmatch(r'[a-z]+', code):
            rows.setdefault(code + '\t' + word, weight)

    # 常用词补充（源词表缺「什么」这类词），拼音现场生成
    if lazy_pinyin is not None:
        for w in list(COMMON_WORDS) + list(EXTRA_PHRASES):
            if len(w) < 2:
                continue
            code = ''.join(lazy_pinyin(w)).lower()
            if not re.fullmatch(r'[a-z]+', code):
                continue
            key = code + '\t' + w
            if rows.get(key, 0) < 1200:
                rows[key] = 1200

        # 分类词库：地名 / 游戏 / 网络语 / 数码 / 美食 / 体育 / 职场
        for cat, words, weight in CATEGORIES:
            n = 0
            for w in words:
                if len(w) < 2:
                    continue
                code = PINYIN_OVERRIDE.get(w)
                if not code:
                    code = ''.join(lazy_pinyin(w)).lower()
                if not re.fullmatch(r'[a-z]{2,24}', code):
                    continue
                key = code + '\t' + w
                if rows.get(key, 0) < weight:
                    rows[key] = weight
                n += 1
            print('  分类 %s: %d 条' % (cat, n))

    out = []
    for k, weight in rows.items():
        code, word = k.split('\t', 1)
        out.append((code, word, weight))
    return out


def common_chars():
    """搜狗常用词库里每个汉字出现的次数（粗略字频），用于候选排序。"""
    freq = Counter()
    lines = open(os.path.join(WS, 'rime-config', 'sogou_common.dict.yaml'),
                encoding='utf-8').read().splitlines()
    start = next((i for i, l in enumerate(lines) if l.strip() == '...'), 0) + 1
    for line in lines[start:]:
        p = line.split('\t')
        if p:
            for ch in p[0]:
                freq[ch] += 1
    return freq


def stroke_rows():
    common = common_chars()
    path = os.path.join(ROOT, 'stroke_source.dict.yaml')
    lines = open(path, encoding='utf-8').read().splitlines()
    start = next((i for i, l in enumerate(lines) if l.strip() == '...'), 0) + 1
    out = []
    seen = set()
    for line in lines[start:]:
        p = line.split('\t')
        if len(p) < 2:
            continue
        word, code = p[0], p[1].strip().lower()
        if len(word) != 1 or not re.fullmatch(r'[hspnz?]+', code):
            continue
        # 保留 BMP CJK Extension A 与 Unified Ideographs。
        # 这部分字在 Android char-based 分桶中仍可正常索引。
        cp = ord(word)
        basic = 0x4E00 <= cp <= 0x9FFF
        extension_a = 0x3400 <= cp <= 0x4DBF
        if not basic and not extension_a and word not in common:
            continue
        weight = 5000 + min(common.get(word, 0), 1000) if word in common else (1000 if basic else 500)
        if word in CHAT_CHARS:
            weight += 2000
        if word in TOP_CHAT:
            weight += 12000
        key = code + '\t' + word
        if key in seen:
            continue
        seen.add(key)
        out.append((code, word, weight))
    return out


def write(name, rows):
    path = os.path.join(ASSETS, name)
    with open(path, 'w', encoding='utf-8', newline='\n') as f:
        for code, word, weight in rows:
            f.write('%s\t%s\t%d\n' % (code, word, weight))
    print('%s: %d 条, %d bytes' % (name, len(rows), os.path.getsize(path)))


if __name__ == '__main__':
    raise SystemExit('gen_dict.py 已弃用；请使用 gen_pinyin.py、gen_stroke.py 和 gen_wubi.py。')
