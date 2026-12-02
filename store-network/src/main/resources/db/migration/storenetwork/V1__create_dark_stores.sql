CREATE SCHEMA IF NOT EXISTS storenetwork;

CREATE TABLE storenetwork.dark_stores
(
    id                    UUID PRIMARY KEY,
    name                  VARCHAR(100)     NOT NULL,
    address               VARCHAR(300)     NOT NULL,
    latitude              DOUBLE PRECISION NOT NULL,
    longitude             DOUBLE PRECISION NOT NULL,
    service_radius_meters INTEGER          NOT NULL,
    time_zone             VARCHAR(64)      NOT NULL,
    status                VARCHAR(20)      NOT NULL,
    created_at            TIMESTAMPTZ      NOT NULL,
    CONSTRAINT dark_stores_latitude_check CHECK (latitude BETWEEN -90 AND 90),
    CONSTRAINT dark_stores_longitude_check CHECK (longitude BETWEEN -180 AND 180),
    CONSTRAINT dark_stores_service_radius_check CHECK (service_radius_meters BETWEEN 100 AND 15000),
    CONSTRAINT dark_stores_status_check CHECK (status IN ('ACTIVE', 'INACTIVE'))
);

-- Finding the stores near a location reads only active stores inside a latitude and longitude box.
CREATE INDEX dark_stores_active_location_idx
    ON storenetwork.dark_stores (latitude, longitude)
    WHERE status = 'ACTIVE';

-- At most one opening window per day. A window whose closes_at is not after opens_at ends on the next day, so
-- 06:00 to 02:00 is open past midnight and 00:00 to 00:00 is open all day.
CREATE TABLE storenetwork.dark_store_opening_hours
(
    store_id    UUID        NOT NULL REFERENCES storenetwork.dark_stores (id) ON DELETE CASCADE,
    day_of_week VARCHAR(9)  NOT NULL,
    opens_at    TIME        NOT NULL,
    closes_at   TIME        NOT NULL,
    PRIMARY KEY (store_id, day_of_week),
    CONSTRAINT dark_store_opening_hours_day_check CHECK (day_of_week IN
                                                         ('MONDAY', 'TUESDAY', 'WEDNESDAY', 'THURSDAY', 'FRIDAY', 'SATURDAY', 'SUNDAY'))
);