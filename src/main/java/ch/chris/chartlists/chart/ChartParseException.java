package ch.chris.chartlists.chart;

public class ChartParseException extends RuntimeException {

    public ChartParseException(String message) {
        super(message);
    }

    public ChartParseException(String message, Throwable cause) {
        super(message, cause);
    }

}
