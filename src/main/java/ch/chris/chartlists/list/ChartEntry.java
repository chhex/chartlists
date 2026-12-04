package ch.chris.chartlists.list;

/** Ein Eintrag einer ChartList, so wie der Chart ihn in dieser Woche geschrieben hat. */
public record ChartEntry(
        long id,
        int listPosition,
        Integer currentRank,
        boolean tie,
        String lastWeekRank,
        String twoWeeksAgoRank,
        String artist,
        String songTitle,
        String label,
        String songwriters,
        Integer spinsTw,
        Integer spinsLw,
        Integer spins2w,
        Integer spinsTotal,
        Long searchBasisId) {

    /** Anzeige wie auf der Quelle: "*26" bei Ties. */
    public String currentRankDisplay() {
        if (currentRank == null) {
            return "";
        }
        return (tie ? "*" : "") + currentRank;
    }

}
