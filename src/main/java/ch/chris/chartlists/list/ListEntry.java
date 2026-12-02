package ch.chris.chartlists.list;

public record ListEntry(
        long id,
        int listPosition,
        Integer rankTw,
        boolean tie,
        String rankLw,
        String rank2w,
        String artist,
        String title,
        String label,
        String songwriters,
        Integer spinsTw,
        Integer spinsLw,
        Integer spins2w,
        Integer spinsTotal) {

    /** Anzeige wie auf der Quelle: "*26" bei Ties. */
    public String rankTwDisplay() {
        if (rankTw == null) {
            return "";
        }
        return (tie ? "*" : "") + rankTw;
    }

}
