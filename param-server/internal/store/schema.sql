-- SQLite 建表 SQL（永久保留已下发参数，保证全局唯一性）

CREATE TABLE IF NOT EXISTS issued_params (
    id           INTEGER PRIMARY KEY AUTOINCREMENT,
    param_hash   TEXT NOT NULL UNIQUE,
    serialno     TEXT NOT NULL UNIQUE,
    imei         TEXT,
    imei2        TEXT,
    android_id   TEXT NOT NULL UNIQUE,
    wifi_mac     TEXT NOT NULL UNIQUE,
    bt_mac       TEXT,
    sim_serial   TEXT,
    gaid         TEXT,  -- Google Advertising ID（归因平台核心 ID）
    profile_id   TEXT NOT NULL,
    country      TEXT,
    issued_at    TEXT NOT NULL,
    issued_to    TEXT
);

CREATE INDEX IF NOT EXISTS idx_serial    ON issued_params(serialno);
CREATE INDEX IF NOT EXISTS idx_imei      ON issued_params(imei);
CREATE INDEX IF NOT EXISTS idx_android   ON issued_params(android_id);
CREATE INDEX IF NOT EXISTS idx_wifi_mac  ON issued_params(wifi_mac);
CREATE INDEX IF NOT EXISTS idx_profile   ON issued_params(profile_id);
CREATE INDEX IF NOT EXISTS idx_issued_at ON issued_params(issued_at);
CREATE INDEX IF NOT EXISTS idx_gaid      ON issued_params(gaid);

CREATE TABLE IF NOT EXISTS meta (
    key   TEXT PRIMARY KEY,
    value TEXT
);


-- 真机设备库取号记录（deviceinfo-sim-10000.json）
CREATE TABLE IF NOT EXISTS issued_devices (
    android_id  TEXT PRIMARY KEY,
    imei        TEXT,
    template_id TEXT,
    issued_at   TEXT NOT NULL,
    issued_to   TEXT
);

CREATE INDEX IF NOT EXISTS idx_dev_template ON issued_devices(template_id);
