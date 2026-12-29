package de.wegelust.region;

import de.wegelust.geo.Coordinate;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OutlineTest {

	/** A square with a hole in the middle, and another square next to it. */
	static final String POLY = """
		square
		1
		   8.0E+00   4.9E+01
		   9.0E+00   4.9E+01
		   9.0E+00   5.0E+01
		   8.0E+00   5.0E+01
		END
		!2
		   8.4   49.4
		   8.6   49.4
		   8.6   49.6
		   8.4   49.6
		   8.4   49.4
		END
		3
		   10   49
		   11   49
		   11   50
		   10   50
		END
		END
		""";

	@Test
	void knowsWhatIsInside() {
		Outline outline = Outline.parse(POLY);

		assertThat(outline.contains(new Coordinate(8.1, 49.1))).isTrue();
		assertThat(outline.contains(new Coordinate(10.5, 49.5))).isTrue();
		assertThat(outline.contains(new Coordinate(8.5, 49.5))).isFalse();
		assertThat(outline.contains(new Coordinate(9.5, 49.5))).isFalse();
		assertThat(outline.contains(new Coordinate(8.5, 50.5))).isFalse();
	}

	@Test
	void rejectsSomethingElse() {
		assertThatThrownBy(() -> Outline.parse("<html><body>Not found</body></html>")).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> Outline.parse("<html>\n<body>\nNot found\n</html>")).isInstanceOf(IllegalArgumentException.class);
	}
}
