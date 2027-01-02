package service.game;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Rules of the game Gift Rain. Products fall into six columns. Eight or more equal products anywhere on the board
 * disappear, new ones fall down, and this goes on until nothing disappears any more. Multiplier boxes stay on the
 * board and raise the points of the whole turn. Nothing is staked, so a player can only win points.
 */
public class GiftRain {

    public static final int COLUMNS = 6, ROWS = 5;
    /** Number of different products. */
    public static final int PRODUCTS = 8;
    /** Free turns per day; more cannot be bought. */
    public static final int DAILY_TURNS = 5;
    /** Most points of one turn. */
    public static final int MAX_POINTS = 20;
    /** Points of a turn in which nothing disappeared. */
    public static final int CONSOLATION = 2;

    /** Number of equal products that disappear. */
    private static final int NEEDED = 8;
    /** Chance of every product in percent; the last ones are rare and give more points. */
    private static final int[] CHANCE = {21, 18, 16, 13, 11, 9, 7, 5};
    private static final int[] VALUE = {2, 2, 3, 3, 4, 5, 6, 8};
    private static final int[] MULTIPLIERS = {2, 2, 2, 3, 3, 5, 10};
    private static final double MULTIPLIER_CHANCE = 0.012;

    /** The board between two falls. */
    public static class Step {
        private final int[][] cells;
        private final int[][] from;
        private final boolean[][] matched;
        private final int points;

        private Step(int[][] cells, int[][] from, boolean[][] matched, int points) {
            this.cells = cells;
            this.from = from;
            this.matched = matched;
            this.points = points;
        }

        /** @return product number of a cell, or a multiplier such as 5 as {@code -5} */
        public int getCell(int column, int row) { return cells[column][row]; }
        /** @return row the cell falls from; negative rows are above the board */
        public int getFrom(int column, int row) { return from[column][row]; }
        /** @return true if the cell disappears after this step */
        public boolean isMatched(int column, int row) { return matched[column][row]; }
        /** @return points of the products that disappear, before the multipliers; 0 in the last step */
        public int getPoints() { return points; }
    }

    private final Random random;
    private final List<Step> steps = new ArrayList<>();
    private int basePoints;
    private int multiplier;

    /**
     * Plays a whole turn. The result is fixed before the animation starts.
     *
     * @param random source of the products
     */
    public GiftRain(Random random) {
        this.random = random;
        int[][] cells = new int[COLUMNS][ROWS];
        int[][] from = new int[COLUMNS][ROWS];
        for (int c = 0; c < COLUMNS; c++) {
            for (int r = 0; r < ROWS; r++) {
                cells[c][r] = draw();
                from[c][r] = r - ROWS;
            }
        }
        Step step = evaluate(cells, from);
        while (step.points > 0) {
            step = fall(step);
        }
    }

    /** Finds the products that disappear and adds the step to the turn. */
    private Step evaluate(int[][] cells, int[][] from) {
        int[] counts = new int[PRODUCTS];
        multiplier = 0;
        for (int[] column : cells) {
            for (int cell : column) {
                if (cell >= 0) counts[cell]++;
                else multiplier -= cell;
            }
        }
        int points = 0;
        for (int p = 0; p < PRODUCTS; p++) {
            // Ten or more give twice, twelve or more three times the points.
            if (counts[p] >= NEEDED) points += VALUE[p] * Math.min(3, 1 + (counts[p] - NEEDED) / 2);
        }
        boolean[][] matched = new boolean[COLUMNS][ROWS];
        for (int c = 0; c < COLUMNS; c++) {
            for (int r = 0; r < ROWS; r++) matched[c][r] = cells[c][r] >= 0 && counts[cells[c][r]] >= NEEDED;
        }
        basePoints += points;
        Step step = new Step(cells, from, matched, points);
        steps.add(step);
        return step;
    }

    /** Lets the remaining cells fall down and fills every column from above. */
    private Step fall(Step old) {
        int[][] cells = new int[COLUMNS][ROWS];
        int[][] from = new int[COLUMNS][ROWS];
        for (int c = 0; c < COLUMNS; c++) {
            int target = ROWS - 1;
            for (int r = ROWS - 1; r >= 0; r--) {
                if (old.matched[c][r]) continue;
                cells[c][target] = old.cells[c][r];
                from[c][target--] = r;
            }
            int missing = target + 1;
            for (int r = target; r >= 0; r--) {
                cells[c][r] = draw();
                from[c][r] = r - missing;
            }
        }
        return evaluate(cells, from);
    }

    private int draw() {
        if (random.nextDouble() < MULTIPLIER_CHANCE) return -MULTIPLIERS[random.nextInt(MULTIPLIERS.length)];
        int number = random.nextInt(100);
        int product = 0;
        while (number >= CHANCE[product]) number -= CHANCE[product++];
        return product;
    }

    /** @return boards of this turn in their order */
    public List<Step> getSteps() { return steps; }

    /** @return sum of the multiplier boxes, at least 1 */
    public int getMultiplier() { return Math.max(1, multiplier); }

    /** @return true if at least one group disappeared */
    public boolean isWin() { return basePoints > 0; }

    /** @return points the player gets */
    public int getPoints() {
        return isWin() ? Math.min(MAX_POINTS, basePoints * getMultiplier()) : CONSOLATION;
    }
}
