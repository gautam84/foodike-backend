-- Supports the bounding-box prefilter of nearby restaurant search.
CREATE INDEX ix_restaurants_lat_lng ON restaurants (latitude, longitude);
