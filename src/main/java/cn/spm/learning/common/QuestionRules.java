package cn.spm.learning.common;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

/** 题库、试卷快照、交卷和错题练习使用同一套判定。 */
public final class QuestionRules {
    private QuestionRules() {}

    private static final Set<String> TYPES = Set.of("SINGLE", "MULTIPLE", "TRUE_FALSE", "FILL", "SHORT");

    public static boolean supported(String type) {
        return type != null && TYPES.contains(type);
    }

    public static boolean choice(String type) {
        return "SINGLE".equals(type) || "MULTIPLE".equals(type);
    }

    public static String answerKey(String type, List<String> options, String raw) {
        if (!supported(type)) throw new IllegalArgumentException("请选择支持的题型");
        if ("SHORT".equals(type)) return null;
        String key = raw == null ? "" : raw.strip();
        if (choice(type)) {
            if (options == null || options.size() < 2 || options.size() > 26)
                throw new IllegalArgumentException("选择题需要 2 到 26 个选项");
            if (options.stream().anyMatch(o -> o == null || o.isBlank()))
                throw new IllegalArgumentException("选项内容不能为空");
            String selected = selection(type, options.size(), key.toUpperCase(Locale.ROOT));
            if (type.equals("MULTIPLE") && !selected.contains(","))
                throw new IllegalArgumentException("多选题至少要有两个正确选项");
            return selected;
        }
        if ("TRUE_FALSE".equals(type)) {
            String truth = key.toUpperCase(Locale.ROOT);
            if (!truth.equals("TRUE") && !truth.equals("FALSE"))
                throw new IllegalArgumentException("请标明判断题的正确答案");
            return truth;
        }
        List<String> choices = key.lines().map(String::strip).filter(s -> !s.isEmpty()).toList();
        if (choices.isEmpty() || choices.size() > 20)
            throw new IllegalArgumentException("填空题请填写 1 到 20 个可接受的答案，每行一个");
        Set<String> distinct = new HashSet<>();
        for (String item : choices) {
            if (item.length()>200) throw new IllegalArgumentException("每个填空答案最多 200 字");
            if (!distinct.add(fold(item))) throw new IllegalArgumentException("请合并重复的填空答案");
        }
        return String.join("\n",choices);
    }

    public static void checkResponse(String type, List<String> options, String text, boolean allowBlank) {
        if (!supported(type)) throw new IllegalArgumentException("这道题的题型无效");
        if (text != null && text.length() > 20000) throw new IllegalArgumentException("单题答案最多 20000 字符");
        if (text == null || text.isBlank()) {
            if (allowBlank) return;
            throw new IllegalArgumentException("请先作答");
        }
        if ("TRUE_FALSE".equals(type) && !Set.of("TRUE","FALSE").contains(text))
            throw new IllegalArgumentException("请选择正确或错误");
        if (choice(type)) selection(type,options.size(),text);
        if ("FILL".equals(type) && (text.length() > 200 || text.indexOf('\n') >= 0 || text.indexOf('\r') >= 0))
            throw new IllegalArgumentException("每题填写一个答案，最多 200 字");
    }

    private static String selection(String type, int count, String text) {
        if ("SINGLE".equals(type) && text.length() != 1)
            throw new IllegalArgumentException("单选题请选择一个正确选项");
        Set<String> marked = new TreeSet<>();
        for (String part : text.split(",",-1)) {
            if (part.length()!=1 || part.charAt(0)<'A' || part.charAt(0)>'Z' || part.charAt(0)-'A'>=count)
                throw new IllegalArgumentException("请从本题提供的选项中选择答案");
            if (!marked.add(part)) throw new IllegalArgumentException("同一选项不能重复选择");
        }
        return String.join(",",marked);
    }

    /** 输入已通过 checkResponse，标准答案来自发布时的快照。 */
    public static boolean correct(String type, String text, String key) {
        if (text == null || text.isBlank()) return false;
        return switch (type) {
            case "MULTIPLE" -> selection(type,26,text).equals(key);
            case "FILL" -> {
                String actual = fold(text);
                yield key.lines().map(QuestionRules::fold).anyMatch(actual::equals);
            }
            case "SINGLE","TRUE_FALSE" -> text.equals(key);
            default -> throw new IllegalArgumentException("简答题需要教师批改");
        };
    }

    // 只折叠全角 ASCII 和英文字母大小写。保留内部空格和数学符号，例如 m² 不等于 m2。
    private static String fold(String text) {
        StringBuilder result = new StringBuilder();
        text.strip().chars().forEach(c -> {
            if (c >= 0xff01 && c <= 0xff5e) c -= 0xfee0;
            if (c == 0x3000) c = ' ';
            if (c >= 'A' && c <= 'Z') c += 'a'-'A';
            result.append((char)c);
        });
        return result.toString();
    }
}
