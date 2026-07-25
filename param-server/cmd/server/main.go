// Package main 参数服务器入口
package main

import (
	"encoding/json"
	"flag"
	"log"
	"os"

	"github.com/gin-gonic/gin"

	"param-server/internal/api"
	"param-server/internal/generator"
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
	)
	flag.Parse()

	if *apiKey == "" {
		*apiKey = os.Getenv("PARAM_SERVER_API_KEY")
	}
	if *apiKey == "" {
		log.Fatal("api key required: use -api-key or PARAM_SERVER_API_KEY env")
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

	// 打开 SQLite
	s, err := store.New(*dbPath)
	if err != nil {
		log.Fatalf("open store: %v", err)
	}
	defer s.Close()

	// 创建生成器
	gen := generator.New(profiles, countries, s)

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

	h := api.New(gen, s)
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
