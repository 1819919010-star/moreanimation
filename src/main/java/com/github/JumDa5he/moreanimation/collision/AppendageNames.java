package com.github.JumDa5he.moreanimation.collision;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * 两端共用名称语法。通过名称校验仍须客户端核验父链、几何、显隐，服务端核验实际射线与距离。
 */
public final class AppendageNames {
    private AppendageNames() {
    }

    private static final Pattern CHARS = Pattern.compile("[a-zA-Z0-9_. \\-\\p{IsHan}]{1,48}");
    private static final Pattern SEPARATORS = Pattern.compile("[_. \\-]");
    private static final String SIDE = "(?:left|right|l|r|左|右)";
    private static final String SEGMENT = "(?:root|base|mid(?:dle)?|tip|end|top|bottom|joint|bone|segment|lower|upper|根|中|尖|末端)";
    private static final String SUFFIX = "[0-9]{0,3}(?:" + SEGMENT + "|[a-z])?[0-9]{0,3}";
    private static final Pattern EAR = Pattern.compile("(" + SIDE + ")?(?:fox|cat|wolf|bunny|rabbit|犬|狐|猫|兔)?(?:ears?|耳朵?)(" + SIDE + ")?" + SUFFIX);
    private static final Pattern TAIL = Pattern.compile(SIDE + "?(?:fox|body|cat|wolf|dragon|m|犬|狐|猫|龙)?(?:tails?|尾巴?|weiba)" + SIDE + "?" + SUFFIX + "|wb[0-9]{0,3}");
    private static final Pattern HELMET = Pattern.compile("(left|right)hear");

    /**
     * 只接受完整的耳朵名称。武器、耳饰、衣袖和 LeftForeArm 等都不能靠子串命中。
     */
    public static int earSide(String name) {
        if (name == null || name.length() > 48) return 0;
        String n = name.toLowerCase(Locale.ROOT);
        if (!n.contains("ear") && !n.contains("耳")) return 0;
        boolean left = valid(HitRegion.EAR_LEFT, name);
        boolean right = valid(HitRegion.EAR_RIGHT, name);
        return left == right ? 0 : left ? -1 : 1;
    }

    /** 大部分骨骼不是耳尾。先对名称归一化一次，再按共有的必要字串过滤，最终仍使用完整语法。 */
    public static boolean candidate(String name) {
        if (name == null || name.isEmpty() || name.length() > 48) return false;
        String key = normalize(name);
        boolean tail = key.contains("tail") || key.contains("尾") || key.contains("weiba") || key.startsWith("wb");
        boolean ear = key.contains("ear") || key.contains("耳");
        if ((!tail && !ear) || !CHARS.matcher(name).matches()) return false;
        return (tail && TAIL.matcher(key).matches()) || (ear && validEar(null, key));
    }

    private static String normalize(String name) {
        if (name.indexOf('_') >= 0 || name.indexOf('.') >= 0 || name.indexOf(' ') >= 0 || name.indexOf('-') >= 0)
            name = SEPARATORS.matcher(name).replaceAll("");
        return name.toLowerCase(Locale.ROOT);
    }

    public static boolean valid(HitRegion region, String name) {
        if (region == null || !region.appendage() || name == null || !CHARS.matcher(name).matches()) return false;
        String key = normalize(name);
        return region == HitRegion.TAIL ? TAIL.matcher(key).matches() : validEar(region, key);
    }

    private static boolean validEar(HitRegion region, String key) {
        var ear = EAR.matcher(key);
        String side;
        if (ear.matches()) {
            if (ear.group(1) != null && ear.group(2) != null) return false;
            side = ear.group(1) == null ? ear.group(2) : ear.group(1);
        } else {
            // 宇航员头盔的左右耳件还需通过模型端结构核验。
            var helmet = HELMET.matcher(key);
            if (!helmet.matches()) return false;
            side = helmet.group(1);
        }
        return region == null || side == null || (side.equals("left") || side.equals("l") || side.equals("左")) == (region == HitRegion.EAR_LEFT);
    }
}
