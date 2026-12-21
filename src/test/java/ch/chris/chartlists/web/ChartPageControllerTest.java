package ch.chris.chartlists.web;

import ch.chris.chartlists.web.ChartPageController.Movement;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ChartPageControllerTest {

    @Test
    void movementAgainstPreviousPeriod() {
        assertThat(ChartPageController.movement(3, "5")).isEqualTo(Movement.UP);
        assertThat(ChartPageController.movement(5, "3")).isEqualTo(Movement.DOWN);
        assertThat(ChartPageController.movement(4, "*4")).isEqualTo(Movement.SAME);
        assertThat(ChartPageController.movement(1, "NEW")).isEqualTo(Movement.NEW);
        assertThat(ChartPageController.movement(1, "-")).isEqualTo(Movement.NEW);
        assertThat(ChartPageController.movement(1, null)).isEqualTo(Movement.NEW);
        assertThat(ChartPageController.movement(1, "RE")).isEqualTo(Movement.NONE);
        assertThat(ChartPageController.movement(null, "3")).isEqualTo(Movement.NONE);
    }
}
