package ch.chris.chartlists.chart;

/** Ein Anbieter von Charts, z.B. "Bluegrass Today" oder "Roots Music Report". */
public record Site(long id, String name, String url) {
}
