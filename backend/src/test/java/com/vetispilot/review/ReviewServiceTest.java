package com.vetispilot.review;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ReviewServiceTest {

    @Test
    void overallIsTheAverageOfTheThreeCriteria() {
        assertThat(ReviewService.overall(5, 5, 4)).isEqualByComparingTo("4.7");
        assertThat(ReviewService.overall(3, 4, 2)).isEqualByComparingTo("3.0");
        assertThat(ReviewService.overall(5, 5, 5)).isEqualByComparingTo("5.0");
    }
}
