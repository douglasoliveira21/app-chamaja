-- ChamaJá: estrutura inicial (PostgreSQL 14 ou superior)

-- Normaliza texto para busca sem acento e sem diferença de maiúsculas.
CREATE FUNCTION f_norm(t text) RETURNS text LANGUAGE sql IMMUTABLE PARALLEL SAFE AS $$
  SELECT translate(lower(coalesce(t, '')), 'áàâãäéèêëíìîïóòôõöúùûüçñ', 'aaaaaeeeeiiiiooooouuuucn')
$$;

-- Distância em km entre dois pontos (Haversine).
CREATE FUNCTION f_distance_km(lat1 float8, lng1 float8, lat2 float8, lng2 float8)
RETURNS float8 LANGUAGE sql IMMUTABLE PARALLEL SAFE AS $$
  SELECT 12742 * asin(sqrt(least(1,
    power(sin(radians(lat2 - lat1) / 2), 2) +
    cos(radians(lat1)) * cos(radians(lat2)) * power(sin(radians(lng2 - lng1) / 2), 2))))
$$;

CREATE TABLE users (
  id                uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  role              text NOT NULL CHECK (role IN ('client', 'professional', 'admin')),
  name              text NOT NULL,
  email             text NOT NULL UNIQUE CHECK (email = lower(email)),
  phone             text,
  password_hash     text,
  google_sub        text UNIQUE,
  avatar_id         uuid,
  status            text NOT NULL DEFAULT 'active' CHECK (status IN ('active', 'suspended', 'deleted')),
  terms_accepted_at timestamptz,
  created_at        timestamptz NOT NULL DEFAULT now(),
  deleted_at        timestamptz
);

CREATE TABLE sessions (
  id              uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  user_id         uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  access_hash     text NOT NULL UNIQUE,
  access_expires  timestamptz NOT NULL,
  refresh_hash    text NOT NULL UNIQUE,
  refresh_expires timestamptz NOT NULL,
  created_at      timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ON sessions (user_id);

CREATE TABLE password_resets (
  user_id    uuid PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
  code_hash  text NOT NULL,
  expires_at timestamptz NOT NULL,
  attempts   int NOT NULL DEFAULT 0
);

CREATE TABLE device_tokens (
  token      text PRIMARY KEY,
  user_id    uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  session_id uuid NOT NULL REFERENCES sessions(id) ON DELETE CASCADE,
  updated_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ON device_tokens (user_id);

CREATE TABLE files (
  id         uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  owner_id   uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  kind       text NOT NULL CHECK (kind IN ('avatar', 'portfolio', 'service', 'request', 'message', 'review')),
  mime       text NOT NULL,
  size       int NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ON files (owner_id);
ALTER TABLE users ADD FOREIGN KEY (avatar_id) REFERENCES files(id) ON DELETE SET NULL;

CREATE TABLE categories (
  id     serial PRIMARY KEY,
  name   text NOT NULL UNIQUE,
  icon   text NOT NULL DEFAULT 'other',
  sort   int NOT NULL DEFAULT 100,
  active boolean NOT NULL DEFAULT true
);

CREATE TABLE professionals (
  user_id          uuid PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
  document         text UNIQUE,
  address          text NOT NULL,
  city             text NOT NULL,
  state            char(2) NOT NULL,
  lat              float8 NOT NULL CHECK (lat BETWEEN -90 AND 90),
  lng              float8 NOT NULL CHECK (lng BETWEEN -180 AND 180),
  description      text NOT NULL DEFAULT '',
  experience       text NOT NULL DEFAULT '',
  hours            text NOT NULL DEFAULT '',
  regions          text NOT NULL DEFAULT '',
  radius_km        int NOT NULL DEFAULT 20 CHECK (radius_km BETWEEN 1 AND 500),
  available        boolean NOT NULL DEFAULT true,
  approval         text NOT NULL DEFAULT 'pending' CHECK (approval IN ('pending', 'approved', 'rejected')),
  rejection_reason text,
  verified         boolean NOT NULL DEFAULT false,
  rating_avg       numeric(3,2) NOT NULL DEFAULT 0,
  rating_count     int NOT NULL DEFAULT 0,
  created_at       timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ON professionals (lat, lng) WHERE approval = 'approved';

CREATE TABLE professional_categories (
  professional_id uuid NOT NULL REFERENCES professionals(user_id) ON DELETE CASCADE,
  category_id     int NOT NULL REFERENCES categories(id),
  PRIMARY KEY (professional_id, category_id)
);
CREATE INDEX ON professional_categories (category_id);

CREATE TABLE portfolio_photos (
  file_id         uuid PRIMARY KEY REFERENCES files(id) ON DELETE CASCADE,
  professional_id uuid NOT NULL REFERENCES professionals(user_id) ON DELETE CASCADE
);
CREATE INDEX ON portfolio_photos (professional_id);

CREATE TABLE profile_views (
  professional_id uuid NOT NULL REFERENCES professionals(user_id) ON DELETE CASCADE,
  viewer_id       uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  day             date NOT NULL DEFAULT current_date,
  PRIMARY KEY (professional_id, viewer_id, day)
);

CREATE TABLE services (
  id              uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  professional_id uuid NOT NULL REFERENCES professionals(user_id) ON DELETE CASCADE,
  name            text NOT NULL,
  description     text NOT NULL DEFAULT '',
  price_cents     int CHECK (price_cents >= 0),
  active          boolean NOT NULL DEFAULT true,
  created_at      timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ON services (professional_id);

CREATE TABLE service_photos (
  file_id    uuid PRIMARY KEY REFERENCES files(id) ON DELETE CASCADE,
  service_id uuid NOT NULL REFERENCES services(id) ON DELETE CASCADE
);
CREATE INDEX ON service_photos (service_id);

CREATE TABLE requests (
  id              uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  client_id       uuid NOT NULL REFERENCES users(id),
  professional_id uuid NOT NULL REFERENCES professionals(user_id),
  category_id     int REFERENCES categories(id),
  description     text NOT NULL,
  address         text NOT NULL,
  desired_date    date,
  status          text NOT NULL DEFAULT 'pending' CHECK (status IN
                    ('pending', 'quoted', 'accepted', 'in_progress', 'completed', 'cancelled', 'declined')),
  acknowledged_at timestamptz,
  closed_by       uuid REFERENCES users(id),
  close_reason    text,
  completed_at    timestamptz,
  created_at      timestamptz NOT NULL DEFAULT now(),
  updated_at      timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ON requests (client_id, updated_at DESC);
CREATE INDEX ON requests (professional_id, updated_at DESC);

CREATE TABLE request_photos (
  file_id    uuid PRIMARY KEY REFERENCES files(id) ON DELETE CASCADE,
  request_id uuid NOT NULL REFERENCES requests(id) ON DELETE CASCADE
);
CREATE INDEX ON request_photos (request_id);

CREATE TABLE quotes (
  id           uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  request_id   uuid NOT NULL REFERENCES requests(id) ON DELETE CASCADE,
  amount_cents int NOT NULL CHECK (amount_cents > 0),
  description  text NOT NULL,
  duration     text NOT NULL DEFAULT '',
  status       text NOT NULL DEFAULT 'pending' CHECK (status IN ('pending', 'accepted', 'rejected', 'replaced')),
  created_at   timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ON quotes (request_id);
CREATE UNIQUE INDEX one_open_quote ON quotes (request_id) WHERE status IN ('pending', 'accepted');

CREATE TABLE messages (
  id         bigserial PRIMARY KEY,
  request_id uuid NOT NULL REFERENCES requests(id) ON DELETE CASCADE,
  sender_id  uuid NOT NULL REFERENCES users(id),
  body       text NOT NULL DEFAULT '',
  file_id    uuid REFERENCES files(id) ON DELETE SET NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  read_at    timestamptz
);
CREATE INDEX ON messages (request_id, id);
CREATE INDEX ON messages (file_id);

CREATE TABLE reviews (
  id              uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  request_id      uuid NOT NULL UNIQUE REFERENCES requests(id) ON DELETE CASCADE,
  client_id       uuid NOT NULL REFERENCES users(id),
  professional_id uuid NOT NULL REFERENCES professionals(user_id) ON DELETE CASCADE,
  rating          int NOT NULL CHECK (rating BETWEEN 1 AND 5),
  comment         text NOT NULL DEFAULT '',
  hidden          boolean NOT NULL DEFAULT false,
  created_at      timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ON reviews (professional_id, created_at DESC);
CREATE INDEX ON reviews (client_id);

CREATE TABLE review_photos (
  file_id   uuid PRIMARY KEY REFERENCES files(id) ON DELETE CASCADE,
  review_id uuid NOT NULL REFERENCES reviews(id) ON DELETE CASCADE
);
CREATE INDEX ON review_photos (review_id);

CREATE TABLE notifications (
  id         bigserial PRIMARY KEY,
  user_id    uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  type       text NOT NULL,
  title      text NOT NULL,
  body       text NOT NULL,
  request_id uuid REFERENCES requests(id) ON DELETE CASCADE,
  read_at    timestamptz,
  created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ON notifications (user_id, id DESC);

CREATE TABLE reports (
  id               uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  reporter_id      uuid NOT NULL REFERENCES users(id),
  reported_user_id uuid NOT NULL REFERENCES users(id),
  reason           text NOT NULL,
  details          text NOT NULL DEFAULT '',
  status           text NOT NULL DEFAULT 'open' CHECK (status IN ('open', 'resolved', 'dismissed')),
  resolution       text,
  created_at       timestamptz NOT NULL DEFAULT now(),
  resolved_at      timestamptz
);
CREATE INDEX ON reports (status, created_at DESC);

CREATE TABLE audit_logs (
  id         bigserial PRIMARY KEY,
  actor_id   uuid REFERENCES users(id) ON DELETE SET NULL,
  action     text NOT NULL,
  entity_id  text,
  data       jsonb,
  created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ON audit_logs (created_at DESC);
