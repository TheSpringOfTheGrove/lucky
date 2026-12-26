package com.hnz.luck5.module.lottery.service;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class LotteryDrawHistoryImageRendererTest {

    @Test
    void shouldKeepReferenceImageSizeAndRows() {
        String image = new LotteryDrawHistoryImageRenderer().render(List.of(
                new LotteryDrawHistoryImageRenderer.Row("20260927268", "22:20", "86165"),
                new LotteryDrawHistoryImageRenderer.Row("20260927267", "22:15", "90333")), false);

        assertThat(image).contains("width=\"381\" height=\"661\"", "期数", "时间", "成功",
                "268", "22:20", "267", "22:15", "#409eff", "#ff4f82", "#8d3299", "#10c957");
        assertThat(image).doesNotContain("20260927268");
        assertThat(image).contains("data-draw-format=\"3\"")
                .doesNotContain(">龙</text>", ">虎</text>", ">琥</text>", ">和</text>");
    }

    @Test
    void rendersAndReplaysTheColoredResultsFromTheFirstAndFourthBalls() {
        LotteryDrawHistoryImageRenderer renderer = new LotteryDrawHistoryImageRenderer();
        List<LotteryDrawHistoryImageRenderer.Row> history = List.of(
                new LotteryDrawHistoryImageRenderer.Row("20260928215", "17:55", "8,1,2,3,9"),
                new LotteryDrawHistoryImageRenderer.Row("20260928214", "17:50", "31280"),
                new LotteryDrawHistoryImageRenderer.Row("20260928213", "17:45", "41249"));
        String image = renderer.render(history, true);
        assertThat(image).containsPattern("<text x=\"343\" y=\"72\" fill=\"#ff1493\"[^>]*>龙</text>")
                .containsPattern("<text x=\"343\" y=\"113\" fill=\"#0000ff\"[^>]*>琥</text>")
                .containsPattern("<text x=\"343\" y=\"154\" fill=\"#00dd44\"[^>]*>和</text>")
                .doesNotContain("x=\"343\" y=\"31\"");
        assertThat(LotteryDrawHistoryImageRenderer.completeSnapshot(image)).isEqualTo(image);

        String normal = renderer.render(history, false);
        assertThat(LotteryDrawHistoryImageRenderer.forPlayMode(image, false)).isEqualTo(normal);
        String resent = LotteryDrawHistoryImageRenderer.forPlayMode(normal, true);
        assertThat(resent).contains(">龙</text>", ">琥</text>", ">和</text>");
        assertThat(LotteryDrawHistoryImageRenderer.forPlayMode(resent, false)).isEqualTo(normal);
    }

    @Test
    void replaysOlderDragonTigerSnapshotsWithTheNewTigerLabel() {
        LotteryDrawHistoryImageRenderer renderer = new LotteryDrawHistoryImageRenderer();
        List<LotteryDrawHistoryImageRenderer.Row> history = List.of(
                new LotteryDrawHistoryImageRenderer.Row("20260928214", "17:50", "31280"));
        String current = renderer.render(history, true);
        String legacy = current.replace("data-draw-format=\"5\"", "data-draw-format=\"4\"")
                .replace(">琥</text>", ">虎</text>");

        assertThat(current).startsWith("<svg data-draw-format=\"5\" xmlns=").contains(">琥</text>");
        assertThat(LotteryDrawHistoryImageRenderer.completeSnapshot(legacy)).isEqualTo(current);
        assertThat(LotteryDrawHistoryImageRenderer.forPlayMode(legacy, true)).isEqualTo(current);
        assertThat(LotteryDrawHistoryImageRenderer.forPlayMode(legacy, false)).isEqualTo(renderer.render(history, false));
    }

    @Test
    void legacySnapshotUpgradeIsIdempotentAndPreservesOriginalRows() {
        String image = "<svg data-draw-format=\"2\" xmlns=\"http://www.w3.org/2000/svg\" width=\"381\" height=\"661\">"
                + "<text x=\"14\" y=\"72\">215</text><text x=\"71\" y=\"72\">17:55</text>"
                + "<text x=\"158\" y=\"72\">9</text><text x=\"195\" y=\"72\">9</text>"
                + "<text x=\"232\" y=\"72\">7</text><text x=\"269\" y=\"72\">9</text>"
                + "<text x=\"306\" y=\"72\">6</text>"
                + "<text x=\"343\" y=\"72\" fill=\"#00dd44\">和</text></svg>";
        String upgraded = LotteryDrawHistoryImageRenderer.completeSnapshot(image);
        assertThat(upgraded).startsWith("<svg data-draw-format=\"3\" xmlns=")
                .contains("215", "17:55")
                .doesNotContain("data-draw-format=\"3\" data-draw-format=\"3\"")
                .doesNotContain(">龙</text>", ">虎</text>", ">和</text>");
        assertThat(LotteryDrawHistoryImageRenderer.completeSnapshot(upgraded)).isEqualTo(upgraded);
        assertThat(upgraded.substring(upgraded.indexOf("<text"), upgraded.indexOf("</svg>")))
                .isEqualTo(image.substring(image.indexOf("<text"), image.indexOf("<text x=\"343\"")));
    }

    @Test
    void malformedDuplicateFormatAttributeIsRepaired() {
        String malformed = "<svg data-draw-format=\"3\" data-draw-format=\"3\" "
                + "xmlns=\"http://www.w3.org/2000/svg\" width=\"381\" height=\"661\">"
                + "<text x=\"14\" y=\"72\">136</text></svg>";

        String repaired = LotteryDrawHistoryImageRenderer.completeSnapshot(malformed);

        assertThat(repaired).startsWith("<svg data-draw-format=\"3\" xmlns=")
                .doesNotContain("data-draw-format=\"3\" data-draw-format=\"3\"")
                .contains(">136</text>");
        assertThat(LotteryDrawHistoryImageRenderer.completeSnapshot(repaired)).isEqualTo(repaired);
    }
}
