package cn.iocoder.yudao.module.education.util;

import cn.iocoder.yudao.module.education.dal.dataobject.EduGradeDO;

import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 年级层级工具。
 *
 * <p>班级跟班升级只依赖年级的层级顺序（七年级→八年级→九年级），
 * 不依赖年级记录的入学年份，避免学校按学年重建年级字典后顺序错乱。</p>
 */
public final class EduGradeLevelUtils {

    private static final Map<Character, Integer> CHINESE_NUMBER = Map.of(
            '一', 1, '二', 2, '三', 3, '四', 4, '五', 5,
            '六', 6, '七', 7, '八', 8, '九', 9, '十', 10);
    private static final Pattern HIGH_SCHOOL = Pattern.compile("高([一二三])");
    private static final Pattern CHINESE_GRADE = Pattern.compile("([一二三四五六七八九十])年级");
    private static final Pattern DIGIT_GRADE = Pattern.compile("([1-9][0-9]?)年级");

    private EduGradeLevelUtils() {
    }

    /**
     * 年级层级：一年级=1 … 九年级=9，高一=10、高二=11、高三=12；无法识别返回 0。
     */
    public static int level(EduGradeDO grade) {
        if (grade == null || grade.getName() == null) {
            return 0;
        }
        String name = grade.getName().trim();
        Matcher high = HIGH_SCHOOL.matcher(name);
        if (high.find()) {
            return 9 + CHINESE_NUMBER.getOrDefault(high.group(1).charAt(0), 0);
        }
        Matcher chinese = CHINESE_GRADE.matcher(name);
        if (chinese.find()) {
            return CHINESE_NUMBER.getOrDefault(chinese.group(1).charAt(0), 0);
        }
        Matcher digit = DIGIT_GRADE.matcher(name);
        if (digit.find()) {
            return Integer.parseInt(digit.group(1));
        }
        return 0;
    }

    /**
     * 按年级层级升序排列；无法识别的年级排在最后，再用入学年份倒序兜底。
     */
    public static List<EduGradeDO> sortByLevel(Collection<EduGradeDO> grades) {
        return grades.stream()
                .sorted(Comparator
                        .comparingInt((EduGradeDO grade) -> {
                            int level = level(grade);
                            return level == 0 ? Integer.MAX_VALUE : level;
                        })
                        .thenComparing(EduGradeDO::getEntryYear,
                                Comparator.nullsLast(Comparator.reverseOrder()))
                        .thenComparing(EduGradeDO::getId,
                                Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();
    }
}
