package com.thanh.cinetogether.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import com.thanh.cinetogether.TestcontainersConfiguration;
import com.thanh.cinetogether.catalog.MovieSelectionCheck.Result;
import com.thanh.cinetogether.catalog.domain.MovieProvider;
import com.thanh.cinetogether.catalog.domain.ProviderUnavailableException;
import com.thanh.cinetogether.catalog.domain.movie.Episode;
import com.thanh.cinetogether.catalog.domain.movie.MovieDetail;
import com.thanh.cinetogether.catalog.domain.movie.MovieType;

// The public question other modules ask the catalog; the provider is replaced by a mock.
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class MovieSelectionCheckTests {

    @Autowired
    private MovieSelectionCheck check;

    @MockitoBean
    private MovieProvider movieProvider;

    @BeforeEach
    void providerIsKKPhim() {
        given(movieProvider.key()).willReturn("kkphim");
    }

    private void providerKnowsASeriesWithTwoEpisodes() {
        given(movieProvider.detail("movie-one")).willReturn(Optional.of(new MovieDetail("kkphim", "movie-one",
                "Movie One", MovieType.SERIES, "A synopsis.", null, null, List.of("Action"),
                List.of(new Episode("tap-1", "Tap 1"), new Episode("tap-2", "Tap 2")))));
    }

    @Test
    void aMovieAndOneOfItsEpisodesAreValid() {
        providerKnowsASeriesWithTwoEpisodes();

        assertThat(check.check("kkphim", "movie-one", "tap-2")).isEqualTo(Result.VALID);
    }

    // A selection may name only the movie; the episode is checked when it is given.
    @Test
    void aKnownMovieWithoutAnEpisodeIsValid() {
        providerKnowsASeriesWithTwoEpisodes();

        assertThat(check.check("kkphim", "movie-one", null)).isEqualTo(Result.VALID);
    }

    @Test
    void aMovieTheProviderDoesNotKnowIsNotFound() {
        given(movieProvider.detail("missing")).willReturn(Optional.empty());

        assertThat(check.check("kkphim", "missing", null)).isEqualTo(Result.MOVIE_NOT_FOUND);
    }

    @Test
    void anotherProviderKeyIsNotFoundWithoutAskingTheProvider() {
        assertThat(check.check("other-provider", "movie-one", null)).isEqualTo(Result.MOVIE_NOT_FOUND);

        verify(movieProvider, never()).detail(any());
    }

    @Test
    void anEpisodeThatIsNotOneOfTheMoviesEpisodesIsNotFound() {
        providerKnowsASeriesWithTwoEpisodes();

        assertThat(check.check("kkphim", "movie-one", "tap-9")).isEqualTo(Result.EPISODE_NOT_FOUND);
    }

    @Test
    void aProviderFailureIsThrownNotReportedAsAnInvalidSelection() {
        given(movieProvider.detail("movie-one")).willThrow(new ProviderUnavailableException("timeout", null));

        assertThatThrownBy(() -> check.check("kkphim", "movie-one", "tap-1"))
                .isInstanceOf(ProviderUnavailableException.class);
    }

}
