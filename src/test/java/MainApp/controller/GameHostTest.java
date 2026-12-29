package MainApp.controller;

import MainApp.dao.GameDao;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

class GameHostTest {

    @Test
    void deckUsesEveryAvailableMovieBeforeRepeating() {
        List<GameDao.MovieInfo> movies = List.of(movie(1), movie(2), movie(3));

        List<GameDao.MovieInfo> deck = GameHost.buildDeck(movies, 6);

        assertEquals(6, deck.size());
        assertEquals(Set.of(1, 2, 3), ids(deck.subList(0, 3)));
        assertEquals(Set.of(1, 2, 3), ids(deck.subList(3, 6)));
        assertHasNoAdjacentRepeat(deck);
    }

    @Test
    void oneAvailableMovieCanRepeatAcrossRounds() {
        List<GameDao.MovieInfo> deck = GameHost.buildDeck(List.of(movie(1)), 4);

        assertEquals(List.of(1, 1, 1, 1),
                deck.stream().map(GameDao.MovieInfo::contentId).toList());
    }

    private static GameDao.MovieInfo movie(int id) {
        return new GameDao.MovieInfo(id, "Movie " + id, "international", null, null, List.of(), List.of());
    }

    private static Set<Integer> ids(List<GameDao.MovieInfo> movies) {
        return movies.stream().map(GameDao.MovieInfo::contentId).collect(Collectors.toSet());
    }

    private static void assertHasNoAdjacentRepeat(List<GameDao.MovieInfo> movies) {
        for (int i = 1; i < movies.size(); i++) {
            assertNotEquals(movies.get(i - 1).contentId(), movies.get(i).contentId(),
                    "A movie should not repeat in consecutive rounds.");
        }
    }
}
