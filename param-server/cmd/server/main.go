// Package main 参数服务器入口
package main

import (
	"encoding/json"
	"flag"
	"log"
	"os"

	"github.com/gin-gonic/gin"

	"param-server/internal/api"
	"param-server/internal/devpool"
	"param-server/internal/generator"
	"param-server/internal/geoip"
	"param-server/internal/model"
	"param-server/internal/store"
)

func main() {
	var (
		addr       = flag.String("addr", ":8000", "listen address")
		apiKey     = flag.String("api-key", "", "API key for authentication (required)")
		profilesPath = flag.String("profiles", "data/profiles-database.json", "profiles database path")
		countriesPath = flag.String("countries", "data/countries.json", "countries database path")
		dbPath     = flag.String("db", "data/issued.db", "sqlite database path")
		mmdbPath   = flag.String("mmdb", "", "MaxMind GeoLite2-City.mmdb path (optional, enables IP-based geo derivation)")
		devicesPath = flag.String("devices", "", "device info pool path (optional, e.g. data/deviceinfo-sim-10000.json)")
	)
	flag.Parse()

	if *apiKey == "" {
		*apiKey = os.Getenv("PARAM_SERVER_API_KEY")
	}
	if *apiKey == "" {
		log.Fatal("api key required: use -api-key or PARAM_SERVER_API_KEY env")
	}
	if *mmdbPath == "" {
		*mmdbPath = os.Getenv("GEOLITE2_PATH") // 兼容环境变量
	}

	// 加载机型指纹库
	profiles, err := loadProfiles(*profilesPath)
	if err != nil {
		log.Fatalf("load profiles: %v", err)
	}
	log.Printf("loaded %d profiles from %s", len(profiles), *profilesPath)

	// 加载国家/运营商
	countries, err := loadCountries(*countriesPath)
	if err != nil {
		log.Fatalf("load countries: %v", err)
	}
	log.Printf("loaded %d countries from %s", len(countries), *countriesPath)

	// 加载真机设备库（可选）
	var pool *devpool.Pool
	if *devicesPath != "" {
		loaded, lerr := devpool.Load(*devicesPath)
		if lerr != nil {
			log.Printf("warning: load device pool failed: %v", lerr)
		} else {
			pool = loaded
			log.Printf("loaded %d devices from %s", pool.Count(), *devicesPath)
		}
	}

	// 打开 SQLite
	s, err := store.New(*dbPath)
	if err != nil {
		log.Fatalf("open store: %v", err)
	}
	defer s.Close()

	// 加载 GeoLite2 mmdb（可选，未配置则禁用 IP 派生，回退到 country 参数）
	var geo *geoip.Lookup
	if *mmdbPath != "" {
		geo, err = geoip.New(*mmdbPath)
		if err != nil {
			log.Printf("warning: load mmdb failed: %v (IP-based geo disabled, fallback to country param)", err)
			geo = nil
		} else {
			log.Printf("loaded mmdb from %s (IP-based geo enabled)", *mmdbPath)
			if geo.Expired() {
				log.Printf("warning: mmdb file is older than 90 days, consider updating from MaxMind")
			}
		}
	} else {
		log.Printf("mmdb path not set (-mmdb or GEOLITE2_PATH), IP-based geo disabled")
	}
	defer geo.Close()

	// 创建生成器
	gen := generator.New(profiles, countries, s, geo)

	// 从 SQLite 灌回之前采集 App 上传过的 profile，避免重启后丢失
	if uploaded, err := s.ListUploadedProfiles(); err != nil {
		log.Printf("warning: list uploaded profiles failed: %v", err)
	} else {
		for _, blob := range uploaded {
			var p model.Profile
			if err := json.Unmarshal([]byte(blob), &p); err != nil {
				log.Printf("warning: unmarshal uploaded profile failed: %v", err)
				continue
			}
			gen.AddProfile(p)
		}
		if len(uploaded) > 0 {
			log.Printf("restored %d uploaded profiles from SQLite", len(uploaded))
		}
	}

	// 启动 HTTP 服务
	gin.SetMode(gin.ReleaseMode)
	r := gin.New()
	r.Use(gin.Logger(), gin.Recovery())

	h := api.New(gen, s, pool, geo)
	h.Register(r, *apiKey)

	log.Printf("param-server listening on %s", *addr)
	if err := r.Run(*addr); err != nil {
		log.Fatal(err)
	}
}

func loadProfiles(path string) ([]model.Profile, error) {
	f, err := os.Open(path)
	if err != nil {
		return nil, err
	}
	defer f.Close()
	var db model.ProfileDB
	dec := json.NewDecoder(f)
	dec.UseNumber() // 保留 json.Number，兼容 date_utc 的 string/int 混合
	if err := dec.Decode(&db); err != nil {
		return nil, err
	}
	return db.Profiles, nil
}

func loadCountries(path string) ([]model.Country, error) {
	data, err := os.ReadFile(path)
	if err != nil {
		return nil, err
	}
	var db model.CountryDB
	if err := json.Unmarshal(data, &db); err != nil {
		return nil, err
	}
	return db.Countries, nil
}
