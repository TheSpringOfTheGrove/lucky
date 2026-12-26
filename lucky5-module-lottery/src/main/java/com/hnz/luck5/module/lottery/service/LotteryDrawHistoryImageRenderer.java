package com.hnz.luck5.module.lottery.service;

import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** A fixed-size, replayable draw image for a room message. */
@Component
public class LotteryDrawHistoryImageRenderer {

    private static final String NORMAL_HEADER = "<svg data-draw-format=\"3\" ";
    private static final String LEGACY_DRAGON_TIGER_HEADER = "<svg data-draw-format=\"4\" ";
    private static final String DRAGON_TIGER_HEADER = "<svg data-draw-format=\"5\" ";
    private static final Pattern SNAPSHOT_HEADER = Pattern.compile(
            "^<svg(?: data-draw-format=\"[^\"]+\")* (?=xmlns=\"http://www.w3.org/2000/svg\" width=\"381\" height=\"661\")");
    private static final Pattern DRAGON_TIGER_LABEL = Pattern.compile("<text x=\"343\" y=\"\\d+\"[^>]*>[龙虎琥和]</text>");
    private static final Pattern LEGACY_TIGER_LABEL = Pattern.compile("(<text x=\"343\" y=\"\\d+\"[^>]*>)虎(</text>)");
    private static final Pattern RESULT_DIGIT = Pattern.compile("<text x=\"(158|269)\" y=\"(\\d{1,3})\"[^>]*>([0-9])</text>");

    public record Row(String period, String time, String result) {
    }

    public String render(List<Row> history, boolean showDragonTiger) {
        StringBuilder svg = new StringBuilder(6500);
        svg.append(showDragonTiger ? DRAGON_TIGER_HEADER : NORMAL_HEADER)
                .append("xmlns=\"http://www.w3.org/2000/svg\" width=\"381\" height=\"661\" viewBox=\"0 0 381 661\">")
                .append("<rect width=\"381\" height=\"661\" fill=\"#fff\"/>")
                .append("<rect x=\"3\" y=\"5\" width=\"375\" height=\"36\" fill=\"#2164dd\"/>");
        label(svg, 11, 31, "期数", "#fff", 23);
        label(svg, 77, 31, "时间", "#fff", 23);
        label(svg, 232, 31, "成功", "#fff", 23);
        for (int index = 0; index < 15; index++) {
            int rowTop = 43 + index * 41;
            if (index % 2 == 0) {
                svg.append("<rect x=\"3\" y=\"").append(rowTop)
                        .append("\" width=\"375\" height=\"40\" fill=\"#ededed\"/>");
            }
            if (history == null || index >= history.size()) continue;
            Row row = history.get(index);
            int baseline = rowTop + 29;
            String period = row.period() == null ? "" : row.period();
            label(svg, 14, baseline, period.substring(Math.max(0, period.length() - 3)), "#555", 22);
            label(svg, 71, baseline, row.time(), "#555", 22);
            String result = row.result() == null ? "" : row.result().replaceAll("\\D", "");
            if (result.length() != 5) continue;
            for (int digit = 0; digit < 5; digit++) {
                char number = result.charAt(digit);
                label(svg, 158 + digit * 37, baseline, String.valueOf(number), digitColor(number), 22);
            }
            if (showDragonTiger) dragonTigerLabel(svg, baseline, result.charAt(0), result.charAt(3));
        }
        return svg.append("</svg>").toString();
    }

    /** Replay mode-aware images as sent and normalize snapshots from earlier releases. */
    public static String completeSnapshot(String image) {
        if (image == null || image.startsWith(DRAGON_TIGER_HEADER + "xmlns=")) return image;
        return forPlayMode(image, image.startsWith(LEGACY_DRAGON_TIGER_HEADER + "xmlns="));
    }

    /** Apply the current mode when resending a saved image, keeping its original rows. */
    static String forPlayMode(String image, boolean showDragonTiger) {
        String targetHeader = showDragonTiger ? DRAGON_TIGER_HEADER : NORMAL_HEADER;
        if (image == null || image.startsWith(targetHeader + "xmlns=") || !image.endsWith("</svg>")) return image;
        Matcher header = SNAPSHOT_HEADER.matcher(image);
        if (!header.find()) return image;

        String updated = header.replaceFirst(targetHeader);
        if (showDragonTiger && image.startsWith(LEGACY_DRAGON_TIGER_HEADER + "xmlns=")) {
            return LEGACY_TIGER_LABEL.matcher(updated).replaceAll("$1琥$2");
        }
        updated = DRAGON_TIGER_LABEL.matcher(updated).replaceAll("");
        if (!showDragonTiger) return updated;

        Map<Integer, char[]> ballsByBaseline = new LinkedHashMap<>();
        Matcher digits = RESULT_DIGIT.matcher(updated);
        while (digits.find()) {
            int baseline = Integer.parseInt(digits.group(2));
            char[] balls = ballsByBaseline.computeIfAbsent(baseline, ignored -> new char[2]);
            balls["158".equals(digits.group(1)) ? 0 : 1] = digits.group(3).charAt(0);
        }
        StringBuilder labels = new StringBuilder();
        ballsByBaseline.forEach((baseline, balls) -> {
            if (balls[0] != 0 && balls[1] != 0) dragonTigerLabel(labels, baseline, balls[0], balls[1]);
        });
        return updated.substring(0, updated.length() - "</svg>".length()) + labels + "</svg>";
    }

    private static void dragonTigerLabel(StringBuilder svg, int y, char first, char fourth) {
        String result = LotteryBettingService.dragonTiger(first, fourth);
        String color = switch (result) {
            case "龙" -> "#ff1493";
            case "虎" -> "#0000ff";
            default -> "#00dd44";
        };
        svg.append("<text x=\"343\" y=\"").append(y).append("\" fill=\"").append(color)
                .append("\" font-size=\"23\" font-weight=\"bold\" font-family=\"SimSun,serif\">")
                .append("虎".equals(result) ? "琥" : result).append("</text>");
    }

    private static void label(StringBuilder svg, int x, int y, String text, String color, int size) {
        svg.append("<text x=\"").append(x).append("\" y=\"").append(y)
                .append("\" fill=\"").append(color).append("\" font-size=\"").append(size)
                .append("\" font-family=\"Times New Roman,SimSun,serif\">")
                .append(escape(text)).append("</text>");
    }

    private static String digitColor(char digit) {
        return switch (digit) {
            case '1' -> "#8d3299";
            case '6' -> "#ff4f82";
            case '8' -> "#409eff";
            case '9' -> "#10c957";
            default -> "#777";
        };
    }

    private static String escape(String text) {
        if (text == null) return "";
        return text.replace("&", "&amp;").replace("<", "&lt;")
                .replace(">", "&gt;").replace("\"", "&quot;");
    }
}
