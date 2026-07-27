// Package generator 参数生成核心
package generator

import (
	"crypto/sha256"
	"encoding/hex"
	"encoding/json"
	"fmt"
	"log"
	"math/rand"
	"strings"
	"time"

	"param-server/internal/geoip"
	"param-server/internal/model"
	"param-server/internal/store"
)

// Generator 参数生成器
type Generator struct {
	profiles  []model.Profile
	countries map[string]model.Country
	store     *store.Store
	geoip     *geoip.Lookup // 可空：未配置 mmdb 时为 nil，IP 选项回退到 country
	rng       *rand.Rand
}

// New 创建生成器（geoip 可为 nil，表示未启用 IP 派生）
func New(profiles []model.Profile, countries []model.Country, s *store.Store, geo *geoip.Lookup) *Generator {
	cmap := make(map[string]model.Country, len(countries))
	for _, c := range countries {
		cmap[c.ISO] = c
	}
	return &Generator{
		profiles:  profiles,
		countries: cmap,
		store:     s,
		geoip:     geo,
		rng:       rand.New(rand.NewSource(time.Now().UnixNano())),
	}
}

// SetGeoip 运行时替换 geoip 查询器（用于热加载 mmdb）
func (g *Generator) SetGeoip(geo *geoip.Lookup) {
	g.geoip = geo
}

// GeoipReady 是否启用 IP 派生
func (g *Generator) GeoipReady() bool {
	return g.geoip != nil
}

// ListProfiles 返回所有机型
func (g *Generator) ListProfiles() []model.Profile {
	return g.profiles
}

// ListCountries 返回所有国家
func (g *Generator) ListCountries() []model.Country {
	out := make([]model.Country, 0, len(g.countries))
	for _, c := range g.countries {
		out = append(out, c)
	}
	return out
}

// AddProfile 运行时追加一个机型到指纹库（采集 App 上传用）
// 返回是否新增（profileId 已存在则更新数据，返回 false）
func (g *Generator) AddProfile(p model.Profile) bool {
	for i, existing := range g.profiles {
		if existing.ProfileID == p.ProfileID {
			g.profiles[i] = p
			return false
		}
	}
	g.profiles = append(g.profiles, p)
	return true
}

// ProfileCount 当前机型总数
func (g *Generator) ProfileCount() int {
	return len(g.profiles)
}

// GenerateOption 生成选项
//
// 优先级（高 → 低）：
//  1. IP    : 通过 mmdb 查询代理 IP，派生国家/坐标/时区（最常用，与代理出口一致）
//  2. Lat/Lon: 调用方指定经纬度（坐标精确但国家用 country 字段）
//  3. Country: 仅指定国家，坐标在国家范围内随机
type GenerateOption struct {
	ProfileID string   // 指定机型 ID，空则随机
	Country   string   // 国家 ISO 码，空则默认 us
	IssuedTo  string   // 下发目标（设备序列号或备注）
	MaxRetry  int      // 查重失败重试次数，默认 3
	IP        string   // 代理 IP，优先级最高，通过 mmdb 派生国家/坐标/时区
	Latitude  *float64 // 指定纬度，nil 则在国家坐标范围内随机（或由 IP 派生）
	Longitude *float64 // 指定经度，nil 则在国家坐标范围内随机（或由 IP 派生）
}

// Generate 生成一套完整参数
func (g *Generator) Generate(opt GenerateOption) (*model.Params, error) {
	if opt.MaxRetry <= 0 {
		opt.MaxRetry = 3
	}
	if opt.Country == "" {
		opt.Country = "us"
	}

	// === 优先级 1：IP 派生（mmdb 查询）===
	// IP 查询成功时，覆盖 country / lat / lon，并优先使用 mmdb 返回的精确时区
	var ipLoc *geoip.Location
	if opt.IP != "" {
		if g.geoip == nil {
			log.Printf("warning: ip=%s but mmdb not loaded, fallback to country=%s", opt.IP, opt.Country)
		} else {
			loc, err := g.geoip.Lookup(opt.IP)
			if err != nil {
				log.Printf("warning: mmdb lookup %s failed: %v, fallback to country=%s", opt.IP, err, opt.Country)
			} else {
				ipLoc = loc
				opt.Country = strings.ToLower(loc.CountryISO) // 覆盖国家
				la, lo := loc.Latitude, loc.Longitude
				opt.Latitude, opt.Longitude = &la, &lo // 覆盖坐标
			}
		}
	}

	country, ok := g.countries[opt.Country]
	if !ok {
		return nil, fmt.Errorf("country not found: %s", opt.Country)
	}

	profile := g.selectProfile(opt.ProfileID)
	if profile.ProfileID == "" {
		return nil, fmt.Errorf("profile not found: %s", opt.ProfileID)
	}

	var lastErr error
	for attempt := 0; attempt < opt.MaxRetry; attempt++ {
		params, err := g.generateOnce(profile, country)
		if err != nil {
			lastErr = err
			continue
		}
		// 经纬度覆盖：IP 派生 > 调用方指定 > 国家范围内随机（generateOnce 已生成）
		if opt.Latitude != nil {
			params.Latitude = *opt.Latitude
		}
		if opt.Longitude != nil {
			params.Longitude = *opt.Longitude
		}
		// === 文化标识注入（时区/语言/国家码），保证与坐标自洽 ===
		// 时区优先级：IP 派生（精确到城市） > countries.json 默认 > UTC
		if ipLoc != nil && ipLoc.Timezone != "" {
			params.Timezone = ipLoc.Timezone
		} else if country.Timezone != "" {
			params.Timezone = country.Timezone
		} else {
			params.Timezone = "UTC"
		}
		// 语言/国家码来自 countries.json（IP 已确定 country，与 country.Language 一致）
		params.Language = country.Language
		params.LocaleCountry = country.LocaleCountry

		// 查重
		exists, err := g.store.Exists(params.Serialno, params.IMEI, params.AndroidID, params.WifiMacAddress)
		if err != nil {
			return nil, fmt.Errorf("check exists: %w", err)
		}
		if exists {
			lastErr = fmt.Errorf("collision on attempt %d", attempt+1)
			continue
		}
		// GAID 单独查重（归因平台核心 ID，必须全局唯一）
		if g.store.ExistsExtra("gaid", params.Gaid) {
			lastErr = fmt.Errorf("gaid collision on attempt %d", attempt+1)
			continue
		}
		// 计算 checksum
		params.Checksum = g.checksum(params)
		params.ProfileID = profile.ProfileID
		params.Country = country.ISO
		params.GeneratedAt = time.Now().UTC().Format(time.RFC3339)

		// 写入存储
		if err := g.store.Record(params, opt.IssuedTo); err != nil {
			return nil, fmt.Errorf("record: %w", err)
		}
		return params, nil
	}
	return nil, fmt.Errorf("generate failed after %d retries: %w", opt.MaxRetry, lastErr)
}

// generateOnce 单次生成（无查重）
func (g *Generator) generateOnce(profile model.Profile, country model.Country) (*model.Params, error) {
	serial, err := GenSerialno()
	if err != nil {
		return nil, err
	}
	imei, err := GenIMEI(pickTAC(profile.TACCodes))
	if err != nil {
		return nil, err
	}
	imei2, err := GenIMEI(pickTAC(profile.TACCodes))
	if err != nil {
		return nil, err
	}
	meid, err := GenMEID()
	if err != nil {
		return nil, err
	}
	androidID, err := GenAndroidID()
	if err != nil {
		return nil, err
	}
	gaid, err := GenGAID()
	if err != nil {
		return nil, err
	}
	wifiMAC, err := GenMAC(pickOUI(profile.WifiOUI))
	if err != nil {
		return nil, err
	}
	btMAC, err := GenMAC(pickOUI(profile.WifiOUI))
	if err != nil {
		return nil, err
	}
	deviceID, err := GenDeviceID()
	if err != nil {
		return nil, err
	}

	// 选运营商
	op := pickOperator(country.Operators)
	mccMNC := op.MCC + op.MNC
	imsi, err := GenIMSI(op.MCC, op.MNC)
	if err != nil {
		return nil, err
	}
	simSerial, err := GenSIMSerial(op.MCC, op.MNC)
	if err != nil {
		return nil, err
	}

	// 经纬度在国家范围内随机
	lat := randRange(country.LatMin, country.LatMax)
	lon := randRange(country.LonMin, country.LonMax)

	// 电话号码：国家码 + 10 位随机
	line1 := fmt.Sprintf("+%s1%09d", countryDialCode(country.ISO), g.rng.Intn(1000000000))

	p := &model.Params{
		// Build
		ProductModel:        profile.Build.Model,
		ProductBrand:        profile.Build.Brand,
		ProductManufacturer: profile.Build.Manufacturer,
		ProductDevice:       profile.Build.Device,
		ProductName:         profile.Build.Name,
		ProductBoard:        profile.Build.Board,

		// Build info
		BuildFingerprint:        profile.BuildInfo.Fingerprint,
		BuildDisplayID:          profile.BuildInfo.DisplayID,
		BuildDescription:        profile.BuildInfo.Description,
		BuildID:                 profile.BuildInfo.ID,
		BuildTags:               profile.BuildInfo.Tags,
		BuildType:               profile.BuildInfo.Type,
		BuildProduct:            profile.BuildInfo.Product,
		BuildUser:               profile.BuildInfo.User,
		BuildHost:               profile.BuildInfo.Host,
		BuildDateUTC:            dateUTCToInt(profile.BuildInfo.DateUTC),
		BuildVersionCodename:    profile.BuildInfo.VersionCodename,
		BuildVersionIncremental: profile.BuildInfo.VersionIncremental,
		BuildVersionRelease:     profile.BuildInfo.VersionRelease,
		BuildVersionSDK:         numToInt(profile.BuildInfo.VersionSDK),

		// bootimage（用 build.date.utc 偏移一点）
		BootimageBuildDateUTC: dateUTCToInt(profile.BuildInfo.DateUTC) + int64(g.rng.Intn(86400)),

		// Hardware
		BootHardware:    profile.Hardware.BootHardware,
		Hardware:        profile.Hardware.Hardware,
		Bootloader:      profile.Hardware.Bootloader,
		BuildBootloader: profile.Hardware.BootloaderBuild,

		// CPU
		ProductCPUAbi:       profile.CPU.ABI,
		ProductCPUAbilist:   profile.CPU.Abilist,
		ProductCPUAbilist32: profile.CPU.Abilist32,
		ProductCPUAbilist64: profile.CPU.Abilist64,
		Arm64Features:       profile.CPU.Arm64Features,
		Arm64Variant:        profile.CPU.Arm64Variant,
		ArmFeatures:         profile.CPU.ArmFeatures,
		ArmVariant:          profile.CPU.ArmVariant,

		// Serial
		Serialno:     serial,
		BootSerialno: serial,

		// Device ID
		DeviceID: deviceID,

		// Screen
		SFLCDDensity:     numToInt(profile.Screen.LCDDensity),
		ScreenLayoutSize: numToInt(profile.Screen.LayoutSize),

		// SIM
		SIMCountryISO:   country.ISO,
		SIMOperator:     mccMNC,
		SIMOperatorName: op.Name,
		SIMSerialNumber: simSerial,
		SIMState:        5, // SIM_STATE_READY
		SubscriberID:    imsi,

		// Network
		NetworkClass:        networkClass(op.NetworkType),
		NetworkCountryISO:   country.ISO,
		NetworkOperator:     mccMNC,
		NetworkOperatorName: op.Name,
		NetworkType:         networkTypeCode(op.NetworkType),
		NetworkTypeName:     op.NetworkType,
		PhoneType:           1, // PHONE_TYPE_GSM
		CID:                 fmt.Sprintf("%d", g.rng.Intn(65535)),
		LAC:                 fmt.Sprintf("%d", g.rng.Intn(65535)),
		MCCMNC:              mccMNC,

		// Phone
		IMEI:        imei,
		IMEI2:       imei2,
		MEID:        meid,
		Line1Number: line1,

		// WiFi
		WifiMacAddress: wifiMAC,
		WifiSSID:       genSSID(profile.Build.Brand, g.rng),
		WifiBSSID:      wifiMAC, // BSSID 通常就是 MAC

		// Bluetooth
		BTMACAddress: btMAC,
		BTName:       fmt.Sprintf("%s-%s", profile.Build.Model, serial[len(serial)-4:]),

		// Location
		Latitude:  lat,
		Longitude: lon,

		// Android ID
		AndroidID: androidID,

		// GAID（Google Advertising ID，归因平台核心依赖）
		Gaid: gaid,

		// Hardware features
		BatteryTechnology:     profile.HardwareFeatures.Battery.Technology,
		BatteryCapacityMah:    numToInt(profile.HardwareFeatures.Battery.CapacityMah),
		BatteryCapacitySource: profile.HardwareFeatures.Battery.CapacitySource,
		MemoryTotalGB:         numToFloat(profile.HardwareFeatures.Memory.TotalGB),
		DataBlockTotalGB:      numToFloat(profile.HardwareFeatures.DataBlock.TotalGB),
		BootTime:              time.Now().Unix() - int64(g.rng.Intn(86400)),
		Rotation:              0,
		MockLocation:          false,
		KernelQEMU:            false,
		VMNativeBridge:        false,
	}
	return p, nil
}

// selectProfile 按 ID 选机型，ID 为空则随机
func (g *Generator) selectProfile(profileID string) model.Profile {
	if profileID == "" {
		return g.profiles[g.rng.Intn(len(g.profiles))]
	}
	for _, p := range g.profiles {
		if p.ProfileID == profileID {
			return p
		}
	}
	return model.Profile{}
}

// Validate 8 条自洽约束校验
func (g *Generator) Validate(p *model.Params) error {
	// 1. SIM 国家 = 网络国家
	if p.SIMCountryISO != p.NetworkCountryISO {
		return fmt.Errorf("SIM country (%s) != network country (%s)", p.SIMCountryISO, p.NetworkCountryISO)
	}
	// 2. SIM operator = network operator
	if p.SIMOperator != p.NetworkOperator {
		return fmt.Errorf("SIM operator (%s) != network operator (%s)", p.SIMOperator, p.NetworkOperator)
	}
	// 3. MCC+MNC 与 SIM operator 一致
	if p.MCCMNC != p.SIMOperator {
		return fmt.Errorf("MCCMNC (%s) != SIM operator (%s)", p.MCCMNC, p.SIMOperator)
	}
	// 4. ro.serialno = ro.boot.serialno
	if p.Serialno != p.BootSerialno {
		return fmt.Errorf("serialno (%s) != boot.serialno (%s)", p.Serialno, p.BootSerialno)
	}
	// 5. fingerprint 必须包含 brand/device
	if !contains(p.BuildFingerprint, p.ProductBrand) || !contains(p.BuildFingerprint, p.ProductDevice) {
		return fmt.Errorf("fingerprint (%s) 不含 brand (%s) 或 device (%s)", p.BuildFingerprint, p.ProductBrand, p.ProductDevice)
	}
	// 6. build.tags 必须 release-keys
	if p.BuildTags != "release-keys" {
		return fmt.Errorf("build.tags (%s) != release-keys", p.BuildTags)
	}
	// 7. build.type 必须 user
	if p.BuildType != "user" {
		return fmt.Errorf("build.type (%s) != user", p.BuildType)
	}
	// 8. IMEI 长度 15
	if len(p.IMEI) != 15 || len(p.IMEI2) != 15 {
		return fmt.Errorf("IMEI length invalid: %s / %s", p.IMEI, p.IMEI2)
	}
	return nil
}

// checksum 整套参数的 SHA256
func (g *Generator) checksum(p *model.Params) string {
	h := sha256.New()
	fmt.Fprintf(h, "%s|%s|%s|%s|%s|%s|%s|%s|%s|%s",
		p.Serialno, p.IMEI, p.IMEI2, p.AndroidID, p.WifiMacAddress, p.BTMACAddress,
		p.SubscriberID, p.SIMSerialNumber, p.DeviceID, p.Gaid)
	return hex.EncodeToString(h.Sum(nil))
}

// --- 辅助函数 ---

// numToInt 将 json.Number 转 int（兼容 string/int 混合字段）
func numToInt(n json.Number) int {
	i, _ := n.Int64()
	return int(i)
}

// numToFloat 将 json.Number 转 float64
func numToFloat(n json.Number) float64 {
	f, _ := n.Float64()
	return f
}

// dateUTCToInt 兼容旧名（保留以防遗漏引用）
func dateUTCToInt(n json.Number) int64 {
	i, _ := n.Int64()
	return i
}

func pickTAC(tacs []string) string {
	if len(tacs) == 0 || (len(tacs) == 1 && tacs[0] == "") {
		// 兜底：用通用 TAC（35 代表 GSM 分配段，后 3 位随机）
		return "35123456"
	}
	return tacs[rand.Intn(len(tacs))]
}

// pickOUI 机型 OUI 为空时兜底返回 Google 的 OUI（04:be:1d）
func pickOUI(oui string) string {
	if oui == "" {
		return "04:be:1d"
	}
	return oui
}

func pickOperator(ops []model.Operator) model.Operator {
	if len(ops) == 0 {
		return model.Operator{MCC: "310", MNC: "260", Name: "T-Mobile", NetworkType: "LTE"}
	}
	return ops[rand.Intn(len(ops))]
}

func randRange(min, max float64) float64 {
	if min >= max {
		return min
	}
	return min + rand.Float64()*(max-min)
}

func networkClass(netType string) int {
	switch netType {
	case "NR":
		return 5 // NETWORK_CLASS_5_G
	case "LTE":
		return 4
	case "HSDPA", "HSUPA", "HSPA":
		return 3
	case "UMTS":
		return 3
	case "EDGE", "GPRS":
		return 2
	default:
		return 1
	}
}

func networkTypeCode(netType string) int {
	switch netType {
	case "NR":
		return 20 // NETWORK_TYPE_NR
	case "LTE":
		return 13
	case "HSDPA":
		return 10
	case "HSUPA":
		return 15
	case "HSPA":
		return 11
	case "UMTS":
		return 3
	case "EDGE":
		return 2
	case "GPRS":
		return 1
	default:
		return 0
	}
}

func genSSID(brand string, rng *rand.Rand) string {
	prefix := brand
	if prefix == "" {
		prefix = "Android"
	}
	return fmt.Sprintf("%s_%04X", prefix, rng.Intn(0xFFFF))
}

func countryDialCode(iso string) string {
	codes := map[string]string{
		"us": "1", "cn": "86", "jp": "81", "kr": "82", "gb": "44",
		"de": "49", "fr": "33", "in": "91", "br": "55", "ru": "7",
	}
	if c, ok := codes[iso]; ok {
		return c
	}
	return "1"
}

func contains(s, sub string) bool {
	return len(s) >= len(sub) && (s == sub || len(sub) == 0 ||
		(len(s) > 0 && len(sub) > 0 && indexOf(s, sub) >= 0))
}

func indexOf(s, sub string) int {
	for i := 0; i <= len(s)-len(sub); i++ {
		if s[i:i+len(sub)] == sub {
			return i
		}
	}
	return -1
}
