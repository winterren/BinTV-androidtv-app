package com.wangshaojie.libretv;

import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;

public class DetailLayoutTest {
    private static List<Catalog.Item> episodesWithNames(String... names) {
        List<Catalog.Item> out = new ArrayList<>();
        for (String n : names) {
            Catalog.Item i = new Catalog.Item();
            i.title = "片名 · " + n;
            i.url = "https://example.com/" + n + ".m3u8";
            out.add(i);
        }
        return out;
    }

    @Test
    public void shortNumericEpisodesKeepDenseGrid() {
        List<Catalog.Item> eps = episodesWithNames("第01集", "第02集", "第03集", "第04集", "第05集", "第06集", "第07集", "第08集");
        assertEquals(8, DetailActivity.episodeColumns(eps, true));
        assertEquals(4, DetailActivity.episodeColumns(eps, false));
    }

    @Test
    public void singleOutlierLongEpisodeDoesNotBreakDenseGrid() {
        List<Catalog.Item> eps = episodesWithNames(
                "第01集", "第02集", "第03集", "第04集", "第05集", "第06集", "第07集",
                "第08集 超长未删减导演剪辑加长纪念特别版国语中字4K HDR");
        assertEquals(8, DetailActivity.episodeColumns(eps, true));
        assertEquals(4, DetailActivity.episodeColumns(eps, false));
    }

    @Test
    public void longDescriptiveEpisodesWidenCellsGracefully() {
        List<Catalog.Item> eps = episodesWithNames(
                "第01期 特别策划：穿越千年的文明印记",
                "第02期 特别策划：山河岁月里的匠心传承",
                "第03期 特别策划：丝路驼铃与海上瓷路");
        assertEquals(2, DetailActivity.episodeColumns(eps, true));
        assertEquals(1, DetailActivity.episodeColumns(eps, false));
    }

    @Test
    public void shortEpisodeLabelTruncatesLongTitlesCleanly() {
        assertEquals("第01集", DetailActivity.shortEpisodeLabel("第01集", 10));
        String cut = DetailActivity.shortEpisodeLabel("第01集超长无敌加长版导演剪辑", 10);
        assertTrue(cut.endsWith("…"));
        assertTrue(DetailActivity.visualWidthUnits(cut) <= 11);
    }
}
