CREATE TABLE imports (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    source_url TEXT NOT NULL,
    kind TEXT NOT NULL CHECK (kind IN ('movie', 'tv')),
    title TEXT NOT NULL,
    title_key TEXT NOT NULL,
    year INTEGER NOT NULL,
    UNIQUE (source_url, kind, title_key, year)
);
