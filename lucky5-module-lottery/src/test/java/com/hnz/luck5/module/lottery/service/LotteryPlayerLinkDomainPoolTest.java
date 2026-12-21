package com.hnz.luck5.module.lottery.service;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class LotteryPlayerLinkDomainPoolTest {

    @Test
    void keepsRequestOriginWhenDomainPoolIsDisabled() {
        LotteryPlayerLinkDomainPool pool = new LotteryPlayerLinkDomainPool(false,
                "82253450.zh-r-iyouxi.com,82253452.zh-r-iyouxi.com",
                "zh-r-iyouxi.com", "82253451.zh-r-iyouxi.com");

        LotteryPlayerLinkDomainPool.SelectedBases selected = pool.select("http://localhost:8080/");

        assertThat(selected.originalBase()).isEqualTo("http://localhost:8080");
        assertThat(selected.shortBase()).isEqualTo("http://localhost:8080");
        assertThat(selected.link5Base()).isEqualTo("http://localhost:8080");
    }

    @Test
    void selectsEachLinkFormatFromItsOwnConfiguredPool() {
        LotteryPlayerLinkDomainPool pool = new LotteryPlayerLinkDomainPool(true,
                "82253450.zh-r-iyouxi.com, 82253452.zh-r-iyouxi.com",
                "zh-r-iyouxi.com", "82253451.zh-r-iyouxi.com");

        for (int attempt = 0; attempt < 50; attempt++) {
            LotteryPlayerLinkDomainPool.SelectedBases selected = pool.select("http://localhost:8080");
            assertThat(selected.originalBase()).isIn(Set.of(
                    "https://82253450.zh-r-iyouxi.com", "https://82253452.zh-r-iyouxi.com"));
            assertThat(selected.shortBase()).isEqualTo("https://zh-r-iyouxi.com");
            assertThat(selected.link5Base()).isEqualTo("https://82253451.zh-r-iyouxi.com");
        }
    }

    @Test
    void ignoresInvalidEntriesAndFallsBackToRequestOriginForAnEmptyPool() {
        LotteryPlayerLinkDomainPool pool = new LotteryPlayerLinkDomainPool(true,
                "not a host,ftp://invalid.example.com", "https://zh-r-iyouxi.com/path", "");

        LotteryPlayerLinkDomainPool.SelectedBases selected = pool.select("https://admin.example.com/path");

        assertThat(selected.originalBase()).isEqualTo("https://admin.example.com");
        assertThat(selected.shortBase()).isEqualTo("https://zh-r-iyouxi.com");
        assertThat(selected.link5Base()).isEqualTo("https://admin.example.com");
    }
}
