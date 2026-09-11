// Package store SQLite 存储层：已下发参数的持久化与查重
package store

import (
	"database/sql"
	_ "embed"
	"fmt"
	"time"

	_ "modernc.org/sqlite"

	"param-server/internal/model"
)

//go:embed schema.sql
var schemaSQL string

// Store SQLite 存储
type Store struct {
	db *sql.DB
}

// New 创建存储实例，自动建表
func New(dbPath string) (*Store, error) {
	// _pragma 配置：WAL 模式提升并发读，busy_timeout 避免锁冲突
	dsn := fmt.Sprintf("%s?_pragma=journal_mode(WAL)&_pragma=busy_timeout(5000)&_pragma=foreign_keys(ON)", dbPath)
	db, err := sql.Open("sqlite", dsn)
	if err != nil {
		return nil, fmt.Errorf("open sqlite: %w", err)
	}

	// 连接池：单写多读
	db.SetMaxOpenConns(1) // SQLite 写锁串行
	db.SetMaxIdleConns(2)

	if _, err := db.Exec(schemaSQL); err != nil {
		return nil, fmt.Errorf("init schema: %w", err)
	}

	return &Store{db: db}, nil
}

// Close 关闭数据库
func (s *Store) Close() error {
	return s.db.Close()
}

// Exists 检查关键字段是否已下发（任一重复即返回 true）
// 用于生成时查重，避免并发下发相同标识
func (s *Store) Exists(serialno, imei, androidID, wifiMAC string) (bool, error) {
	const q = `SELECT 1 FROM issued_params
	           WHERE serialno = ? OR imei = ? OR android_id = ? OR wifi_mac = ?
	           LIMIT 1`
	var one int
	err := s.db.QueryRow(q, serialno, imei, androidID, wifiMAC).Scan(&one)
	if err == sql.ErrNoRows {
		return false, nil
	}
	if err != nil {
		return false, fmt.Errorf("query exists: %w", err)
	}
	return true, nil
}

// ExistsExtra 检查附加字段是否已下发（如 gaid）
// fieldName 必须是 issued_params 表中的列名，避免 SQL 注入
func (s *Store) ExistsExtra(fieldName, value string) bool {
	// 白名单校验
	allowed := map[string]bool{"gaid": true, "bt_mac": true, "sim_serial": true, "imei2": true}
	if !allowed[fieldName] || value == "" {
		return false
	}
	q := fmt.Sprintf(`SELECT 1 FROM issued_params WHERE %s = ? LIMIT 1`, fieldName)
	var one int
	err := s.db.QueryRow(q, value).Scan(&one)
	if err == sql.ErrNoRows {
		return false
	}
	return err == nil
}

// Record 插入一条已下发记录
func (s *Store) Record(p *model.Params, issuedTo string) error {
	const q = `INSERT INTO issued_params
	           (param_hash, serialno, imei, imei2, android_id, wifi_mac, bt_mac,
	            sim_serial, gaid, profile_id, country, issued_at, issued_to)
	           VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`
	_, err := s.db.Exec(q,
		p.Checksum, p.Serialno, p.IMEI, p.IMEI2, p.AndroidID, p.WifiMacAddress, p.BTMACAddress,
		p.SIMSerialNumber, p.Gaid, p.ProfileID, p.Country, time.Now().UTC().Format(time.RFC3339), issuedTo)
	if err != nil {
		return fmt.Errorf("insert issued_params: %w", err)
	}
	return nil
}

// Count 已下发总数
func (s *Store) Count() (int64, error) {
	const q = `SELECT COUNT(*) FROM issued_params`
	var n int64
	err := s.db.QueryRow(q).Scan(&n)
	return n, err
}

// SaveUploadedProfile 持久化采集 App 上传的机型（JSON blob 存储于 meta 表）
func (s *Store) SaveUploadedProfile(profileID, jsonBlob string) error {
	const q = `INSERT INTO meta(key, value) VALUES (?, ?)
	           ON CONFLICT(key) DO UPDATE SET value = excluded.value`
	_, err := s.db.Exec(q, "profile:"+profileID, jsonBlob)
	return err
}

// ListUploadedProfiles 列出所有已上传的机型（从 meta 表读取）
func (s *Store) ListUploadedProfiles() ([]string, error) {
	const q = `SELECT value FROM meta WHERE key LIKE 'profile:%'`
	rows, err := s.db.Query(q)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	var out []string
	for rows.Next() {
		var v string
		if err := rows.Scan(&v); err != nil {
			return nil, err
		}
		out = append(out, v)
	}
	return out, rows.Err()
}

// ListByProfile 按机型查询已下发记录
func (s *Store) ListByProfile(profileID string, limit int) ([]model.IssuedRecord, error) {
	const q = `SELECT id, param_hash, serialno, imei, android_id, wifi_mac, bt_mac,
	                  profile_id, country, issued_at, issued_to
	           FROM issued_params WHERE profile_id = ? ORDER BY id DESC LIMIT ?`
	rows, err := s.db.Query(q, profileID, limit)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	return scanRows(rows)
}

// ListRecent 最近下发的 N 条记录
func (s *Store) ListRecent(limit int) ([]model.IssuedRecord, error) {
	const q = `SELECT id, param_hash, serialno, imei, android_id, wifi_mac, bt_mac,
	                  profile_id, country, issued_at, issued_to
	           FROM issued_params ORDER BY id DESC LIMIT ?`
	rows, err := s.db.Query(q, limit)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	return scanRows(rows)
}

func scanRows(rows *sql.Rows) ([]model.IssuedRecord, error) {
	var out []model.IssuedRecord
	for rows.Next() {
		var r model.IssuedRecord
		if err := rows.Scan(&r.ID, &r.ParamHash, &r.Serialno, &r.IMEI, &r.AndroidID,
			&r.WifiMAC, &r.BTMAC, &r.ProfileID, &r.Country, &r.IssuedAt, &r.IssuedTo); err != nil {
			return nil, err
		}
		out = append(out, r)
	}
	return out, rows.Err()
}

// ---- 真机设备库取号记录 ----

// DeviceIssued 该设备是否已取号
func (s *Store) DeviceIssued(androidID string) bool {
	const q = `SELECT 1 FROM issued_devices WHERE android_id = ? LIMIT 1`
	var one int
	err := s.db.QueryRow(q, androidID).Scan(&one)
	return err == nil
}

// RecordDevice 记录取号（重复取号则更新时间/归属）
func (s *Store) RecordDevice(androidID, imei, templateID, issuedTo string) error {
	const q = `INSERT INTO issued_devices(android_id, imei, template_id, issued_at, issued_to)
	           VALUES(?, ?, ?, ?, ?)
	           ON CONFLICT(android_id) DO UPDATE SET
	             imei=excluded.imei,
	             template_id=excluded.template_id,
	             issued_at=excluded.issued_at,
	             issued_to=excluded.issued_to`
	_, err := s.db.Exec(q, androidID, imei, templateID,
		time.Now().UTC().Format(time.RFC3339), issuedTo)
	if err != nil {
		return fmt.Errorf("insert issued_devices: %w", err)
	}
	return nil
}

// DeviceIssuedCount 已取号总数
func (s *Store) DeviceIssuedCount() (int64, error) {
	const q = `SELECT COUNT(*) FROM issued_devices`
	var n int64
	err := s.db.QueryRow(q).Scan(&n)
	return n, err
}

// DeviceIssuedCountByTemplate 各模板已取号数
func (s *Store) DeviceIssuedCountByTemplate() (map[string]int64, error) {
	const q = `SELECT template_id, COUNT(*) FROM issued_devices GROUP BY template_id`
	rows, err := s.db.Query(q)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	out := map[string]int64{}
	for rows.Next() {
		var t string
		var n int64
		if err := rows.Scan(&t, &n); err != nil {
			return nil, err
		}
		out[t] = n
	}
	return out, rows.Err()
}
