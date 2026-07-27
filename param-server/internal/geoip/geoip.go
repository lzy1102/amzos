// Package geoip 基于 MaxMind GeoLite2-City.mmdb 的 IP 地理位置查询
//
// 用途：根据代理 IP 派生国家、城市、经纬度、时区，使生成的参数与代理 IP 完全自洽。
//
// 数据流：
//   /api/v1/profiles/random?ip=1.2.3.4
//     → Lookup("1.2.3.4")
//     → {CountryISO: "US", City: "San Francisco", Lat: 37.77, Lon: -122.41, Timezone: "America/Los_Angeles"}
//     → Generator 注入到 Params（坐标/SIM 国家/时区/语言 全部一致）
//
// mmdb 文件来源（需注册免费 MaxMind 账号）：
//   https://dev.maxmind.com/geoip/geolite2-free-geolocation-database
//   下载 GeoLite2-City.mmdb 放到 param-server/data/ 目录
//
// 性能：mmdb 文件 ~70MB，启动时一次性加载到内存（常驻 ~30MB），单次查询 < 1μs
package geoip

import (
	"fmt"
	"net"
	"os"
	"sync"
	"time"

	"github.com/oschwald/geoip2-golang"
)

// Location IP 查询结果
type Location struct {
	CountryISO string  // 国家 ISO 码（小写：us/cn/jp）
	Country    string  // 国家名（英文：United States）
	City       string  // 城市名（英文：San Francisco）
	Latitude   float64 // 纬度
	Longitude  float64 // 经度
	Timezone   string  // IANA 时区（America/Los_Angeles）
	PostalCode string  // 邮政编码（可选）
}

// Lookup mmdb 查询器
type Lookup struct {
	db     *geoip2.Reader
	mu     sync.RWMutex
	expire time.Time // mmdb 文件检查时间，用于过期提醒
}

// New 加载 mmdb 文件
//
// 路径为空或文件不存在时返回 nil + error，调用方应回退到 country 参数。
func New(mmdbPath string) (*Lookup, error) {
	if mmdbPath == "" {
		return nil, fmt.Errorf("mmdb path empty")
	}
	if _, err := os.Stat(mmdbPath); err != nil {
		return nil, fmt.Errorf("mmdb not found: %s (%w)", mmdbPath, err)
	}
	db, err := geoip2.Open(mmdbPath)
	if err != nil {
		return nil, fmt.Errorf("open mmdb: %w", err)
	}
	info, _ := os.Stat(mmdbPath)
	return &Lookup{
		db:     db,
		expire: info.ModTime().Add(90 * 24 * time.Hour), // 90 天后过期
	}, nil
}

// Lookup 查询 IP 地理位置
//
// 内网/保留 IP 返回 error，调用方应回退到 country 参数。
func (l *Lookup) Lookup(ipStr string) (*Location, error) {
	if l == nil || l.db == nil {
		return nil, fmt.Errorf("mmdb not loaded")
	}
	ip := net.ParseIP(ipStr)
	if ip == nil {
		return nil, fmt.Errorf("invalid ip: %s", ipStr)
	}
	if ip.IsPrivate() || ip.IsLoopback() || ip.IsUnspecified() || ip.IsLinkLocalUnicast() {
		return nil, fmt.Errorf("private/loopback ip not in mmdb: %s", ipStr)
	}

	l.mu.RLock()
	defer l.mu.RUnlock()

	city, err := l.db.City(ip)
	if err != nil {
		return nil, fmt.Errorf("mmdb lookup: %w", err)
	}
	if city.Country.IsoCode == "" {
		return nil, fmt.Errorf("ip not in mmdb: %s", ipStr)
	}

	loc := &Location{
		CountryISO: city.Country.IsoCode,
		Country:    city.Country.Names["en"],
		City:       city.City.Names["en"],
		Latitude:   city.Location.Latitude,
		Longitude:  city.Location.Longitude,
		Timezone:   city.Location.TimeZone,
		PostalCode: city.Postal.Code,
	}
	// 兜底：mmdb 偶尔返回空时区
	if loc.Timezone == "" {
		loc.Timezone = "America/New_York"
	}
	return loc, nil
}

// Expired mmdb 是否过期（>90 天未更新）
func (l *Lookup) Expired() bool {
	if l == nil {
		return true
	}
	return time.Now().After(l.expire)
}

// Close 释放 mmdb 句柄
func (l *Lookup) Close() error {
	if l == nil || l.db == nil {
		return nil
	}
	return l.db.Close()
}
