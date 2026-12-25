package app.materialclock.data

/**
 * The five starting points the widget editor opens on, plus "Custom" as the sixth tile.
 *
 * A preset is a whole [WidgetConfig], not a hint; picking one replaces every field. That is what
 * makes the grid honest: the tile is rendered by the same code that will draw the widget, so what
 * is on the tile is exactly what lands on the home screen.
 *
 * They are chosen to span the axes rather than to be five variations of a circle: between them they
 * cover four face shapes, all three numeral treatments plus none, all four mark styles plus none,
 * and six of the eleven hand styles. Anything a preset does not reach is one tap away in Custom.
 */
enum class WidgetPreset(val label: String, val config: WidgetConfig) {

    /** The default: a filled circle, four numerals, dots between them. */
    CLASSIC(
        "Classic",
        WidgetConfig(),
    ),

    /** No container at all: a hairline ring, two needles, and a disc for the seconds. */
    BARE(
        "Bare",
        WidgetConfig(
            faceFill = FaceFill.NONE,
            outline = OutlineStyle.THIN,
            hourHand = HandStyle.NEEDLE,
            minuteHand = HandStyle.NEEDLE,
            secondHand = HandStyle.DOT,
            numerals = NumeralSystem.NONE,
            indexSet = IndexSet.NONE,
            minorIndices = MinorIndex.NONE,
        ),
    ),

    /** Twelve Roman numerals turned with the outline, the way a dial has always set them. */
    ROMAN(
        "Roman",
        WidgetConfig(
            shape = FaceShape.SQUIRCLE,
            hourHand = HandStyle.TAPER,
            minuteHand = HandStyle.TAPER,
            numerals = NumeralSystem.ROMAN,
            indexSet = IndexSet.ALL_TWELVE,
            minorIndices = MinorIndex.NONE,
            numeralSize = NumeralSize.SMALL,
            // Upright, not turned. Turning is right for a bezel of digits, but a Roman numeral
            // turned onto its side stops being read as a number at all. `III` at three o'clock
            // becomes three stacked dashes.
            numeralLayout = NumeralLayout.SHAPE_UPRIGHT,
            numeralWeight = NumeralWeight.LIGHT,
        ),
    ),

    /** Sixty ticks and arrowheads: no numerals, and none needed. */
    RAILWAY(
        "Railway",
        WidgetConfig(
            shape = FaceShape.ROUNDED_SQUARE,
            hourHand = HandStyle.ARROW,
            minuteHand = HandStyle.ARROW,
            secondHand = HandStyle.BALL,
            numerals = NumeralSystem.NONE,
            indexSet = IndexSet.NONE,
            minorIndices = MinorIndex.TICKS_60,
        ),
    ),

    /** The expressive one: a flower outline, open rings for the hours, leaf hands. */
    BLOOM(
        "Bloom",
        WidgetConfig(
            shape = FaceShape.FLOWER,
            hourHand = HandStyle.LEAF,
            minuteHand = HandStyle.LEAF,
            numerals = NumeralSystem.NONE,
            indexSet = IndexSet.NONE,
            minorIndices = MinorIndex.RINGS,
        ),
    ),

    /** Playful 12-sided scalloped cookie with chunky rounded quarters and a 4:30 date window. */
    COOKIE(
        "Cookie",
        WidgetConfig(
            shape = FaceShape.COOKIE_12,
            hourHand = HandStyle.BATON,
            minuteHand = HandStyle.BATON,
            secondHand = HandStyle.DOT,
            numerals = NumeralSystem.ARABIC,
            indexSet = IndexSet.QUARTERS,
            minorIndices = MinorIndex.DOTS,
            numeralSize = NumeralSize.LARGE,
            numeralWeight = NumeralWeight.BOLD,
            numeralRound = NumeralRound.FULL,
            date = DateMode.DAY,
            datePosition = DatePosition.FOUR_THIRTY,
        ),
    ),

    /** Architectural Swiss square: sharp corners, tall 12 only, twelve clean ticks, bold batons. */
    BAUHAUS(
        "Bauhaus",
        WidgetConfig(
            shape = FaceShape.SQUARE_SHARP,
            outline = OutlineStyle.THICK,
            hourHand = HandStyle.BATON,
            minuteHand = HandStyle.BATON,
            secondHand = HandStyle.BALL,
            numerals = NumeralSystem.ARABIC,
            indexSet = IndexSet.TWELVE_ONLY,
            minorIndices = MinorIndex.TICKS,
            numeralSize = NumeralSize.LARGE,
            numeralWidth = NumeralWidth.CONDENSED,
            numeralWeight = NumeralWeight.BLACK,
        ),
    ),

    /** Soft four-leaf Material 3 Expressive silhouette with wide numerals and diamond hands. */
    CLOVER(
        "Clover",
        WidgetConfig(
            shape = FaceShape.CLOVER_4,
            hourHand = HandStyle.DIAMOND,
            minuteHand = HandStyle.DIAMOND,
            secondHand = HandStyle.OFF,
            numerals = NumeralSystem.ARABIC,
            indexSet = IndexSet.QUARTERS,
            minorIndices = MinorIndex.NONE,
            numeralSize = NumeralSize.MEDIUM,
            numeralWidth = NumeralWidth.WIDE,
            numeralWeight = NumeralWeight.BOLD,
            numeralRound = NumeralRound.SOFT,
        ),
    ),

    /** Radiant sunny outline, twelve minimal ticks, hollowed outlined hands, and a floating ring second hand. */
    SUNBURST(
        "Sunburst",
        WidgetConfig(
            shape = FaceShape.SUNNY,
            outline = OutlineStyle.THIN,
            hourHand = HandStyle.OUTLINE,
            minuteHand = HandStyle.OUTLINE,
            secondHand = HandStyle.RING,
            numerals = NumeralSystem.NONE,
            indexSet = IndexSet.NONE,
            minorIndices = MinorIndex.TICKS,
        ),
    ),

    /** Precision aviation chronograph: 60 railway ticks, full 12 numerals, needle hands, weekday+day aperture. */
    CHRONO(
        "Chrono",
        WidgetConfig(
            shape = FaceShape.CIRCLE,
            outline = OutlineStyle.HAIRLINE,
            hourHand = HandStyle.NEEDLE,
            minuteHand = HandStyle.NEEDLE,
            secondHand = HandStyle.BALL,
            numerals = NumeralSystem.ARABIC,
            indexSet = IndexSet.ALL_TWELVE,
            minorIndices = MinorIndex.TICKS_60,
            numeralSize = NumeralSize.SMALL,
            numeralWeight = NumeralWeight.MEDIUM,
            date = DateMode.DAY_WEEKDAY,
            datePosition = DatePosition.THREE,
        ),
    ),

    /** Expressive horizontal stadium pill with shape-hugging quarters and a 6:00 day window. */
    PILL(
        "Pill",
        WidgetConfig(
            shape = FaceShape.PILL,
            pillOrientation = PillOrientation.HORIZONTAL,
            fit = FitMode.STRETCH,
            hourHand = HandStyle.TAPER,
            minuteHand = HandStyle.TAPER,
            secondHand = HandStyle.DOT,
            numerals = NumeralSystem.ARABIC,
            indexSet = IndexSet.QUARTERS,
            minorIndices = MinorIndex.DOTS,
            numeralLayout = NumeralLayout.SHAPE_UPRIGHT,
            numeralSize = NumeralSize.MEDIUM,
            numeralWeight = NumeralWeight.BOLD,
            date = DateMode.DAY,
            datePosition = DatePosition.SIX,
        ),
    ),
    ;

    companion object {
        /** The preset [config] is exactly, or null when the configuration has been hand-edited. */
        fun matching(config: WidgetConfig): WidgetPreset? = entries.firstOrNull { it.config == config }
    }
}
