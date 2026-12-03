package ar.com.martinrevert.movienotifier.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public class MovieDetailsResponse {

    private Data data;

    public Data getData() {
        return data;
    }

    public void setData(Data data) {
        this.data = data;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Data {

        private Movie movie;

        public Movie getMovie() {
            return movie;
        }

        public void setMovie(Movie movie) {
            this.movie = movie;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Movie {

        private List<String> genres;

        private String language;

        private String country;

        @JsonProperty("rating")
        private Double rating;

        private Integer year;

        @JsonProperty("medium_cover_image")
        private String mediumCoverImage;

        @JsonProperty("large_cover_image")
        private String largeCoverImage;

        public List<String> getGenres() {
            return genres;
        }

        public void setGenres(List<String> genres) {
            this.genres = genres;
        }

        public String getLanguage() {
            return language;
        }

        public void setLanguage(String language) {
            this.language = language;
        }

        public String getCountry() {
            return country;
        }

        public void setCountry(String country) {
            this.country = country;
        }

        public Double getRating() {
            return rating;
        }

        public void setRating(Double rating) {
            this.rating = rating;
        }

        public Integer getYear() {
            return year;
        }

        public void setYear(Integer year) {
            this.year = year;
        }

        public String getMediumCoverImage() {
            return mediumCoverImage;
        }

        public void setMediumCoverImage(String mediumCoverImage) {
            this.mediumCoverImage = mediumCoverImage;
        }

        public String getLargeCoverImage() {
            return largeCoverImage;
        }

        public void setLargeCoverImage(String largeCoverImage) {
            this.largeCoverImage = largeCoverImage;
        }
    }
}
