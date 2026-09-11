package api

import (
	"fmt"
	"math/rand"
	"strconv"
	"strings"

	"github.com/gin-gonic/gin"

	"param-server/internal/devpool"
	"param-server/internal/generator"
	"param-server/internal/model"
)

// countryMap ISO(小写) -> Country
func (h *Handler) countryMap() map[string]model.Country {
	out := map[string]model.Country{}
	for _, c := range h.gen.ListCountries() {
		out[strings.ToLower(c.ISO)] = c
	}
	return out
}

func randRange(min, max float64) float64 {
	if max <= min {
		return min
	}
	return min + rand.Float64()*(max-min)
}

// enrichDevice 给真机参数补充坐标/时区/语言：
//   - ?ip=1.2.3.4      mmdb 派生坐标+时区（国家与网络国家不一致时以 ip 国家为语言）
//   - ?lat=&lon=       显式坐标（优先于 ip）
//   - ?country=us      驱动 timezone/language/locale_country（未给 ip 时坐标在国家范围内随机）
//   - ?timezone= / ?language= / ?locale_country=  显式覆盖
func (h *Handler) enrichDevice(c *gin.Context, d *devpool.Device) map[string]string {
	out := make(map[string]string, len(d.Params)+8)
	for k, v := range d.Params {
		out[k] = v
	}

	ipStr := strings.TrimSpace(c.Query("ip"))
	countryISO := strings.ToLower(strings.TrimSpace(c.Query("country")))
	latStr, lonStr := c.Query("lat"), c.Query("lon")
	tzOverride := c.Query("timezone")
	langOverride := c.Query("language")
	locOverride := c.Query("locale_country")

	// IP 查询
	var loc *LocationInfo
	if ipStr != "" && h.geo != nil {
		if l, err := h.geo.Lookup(ipStr); err == nil {
			loc = &LocationInfo{
				CountryISO: strings.ToLower(l.CountryISO),
				Latitude:   l.Latitude,
				Longitude:  l.Longitude,
				Timezone:   l.Timezone,
			}
		}
	}

	// 国家优先级：显式 > IP > 真机自身网络国家
	if countryISO == "" && loc != nil {
		countryISO = loc.CountryISO
	}
	if countryISO == "" {
		if dc := out["networkcountryiso"]; dc != "" {
			countryISO = strings.ToLower(dc)
		} else if dc := out["_country"]; dc != "" {
			countryISO = strings.ToLower(dc)
		}
	}
	countries := h.countryMap()
	country, hasCountry := countries[countryISO]

	// ?rewriteCarrier=1：目标国家与真机网络国家不一致时，按目标国家运营商重写 SIM/网络字段
	if hasCountry && queryBool(c, "rewriteCarrier") {
		devCountry := strings.ToLower(out["networkcountryiso"])
		if devCountry == "" {
			devCountry = strings.ToLower(out["_country"])
		}
		if countryISO != "" && countryISO != devCountry {
			rewriteCarrier(out, country)
		}
	}

	// 经纬度：显式 > IP > 国家范围内随机
	lat, lon := 0.0, 0.0
	hasLatLon := false
	if latStr != "" && lonStr != "" {
		if a, err1 := strconv.ParseFloat(latStr, 64); err1 == nil {
			if b, err2 := strconv.ParseFloat(lonStr, 64); err2 == nil {
				lat, lon, hasLatLon = a, b, true
			}
		}
	} else if loc != nil {
		lat, lon, hasLatLon = loc.Latitude, loc.Longitude, true
	} else if hasCountry {
		lat = randRange(country.LatMin, country.LatMax)
		lon = randRange(country.LonMin, country.LonMax)
		hasLatLon = true
	}
	if hasLatLon {
		out["latitude"] = strconv.FormatFloat(lat, 'f', 6, 64)
		out["longitude"] = strconv.FormatFloat(lon, 'f', 6, 64)
	}

	// 时区：显式 > IP > 国家
	tz := tzOverride
	if tz == "" && loc != nil {
		tz = loc.Timezone
	}
	if tz == "" && hasCountry {
		tz = country.Timezone
	}
	if tz != "" {
		out["timezone"] = tz
	}

	// 语言/locale：显式 > 国家
	lang := langOverride
	if lang == "" && hasCountry {
		lang = country.Language
	}
	lc := locOverride
	if lc == "" && hasCountry {
		lc = country.LocaleCountry
	}
	if lang != "" {
		out["language"] = lang
	}
	if lc != "" {
		out["locale_country"] = lc
	}
	if countryISO != "" {
		out["_country"] = countryISO
	}
	return out
}

// LocationInfo enrich 用的精简位置信息
type LocationInfo struct {
	CountryISO string
	Latitude   float64
	Longitude  float64
	Timezone   string
}

func queryBool(c *gin.Context, name string) bool {
	v := strings.ToLower(strings.TrimSpace(c.Query(name)))
	return v == "1" || v == "true" || v == "yes"
}

// rewriteCarrier 按目标国家运营商重写 SIM/网络/IMSI/ICCID/号码，保证与 country/IP 自洽
func rewriteCarrier(out map[string]string, country model.Country) {
	if len(country.Operators) == 0 {
		return
	}
	op := country.Operators[rand.Intn(len(country.Operators))]
	mccmnc := op.MCC + op.MNC
	iso := strings.ToLower(country.ISO)
	out["simcountryiso"] = iso
	out["networkcountryiso"] = iso
	out["simoperator"] = mccmnc
	out["networkoperator"] = mccmnc
	out["mcc_mnc"] = mccmnc
	out["simoperatorname"] = op.Name
	out["networkoperatorname"] = op.Name
	out["networktypename"] = op.NetworkType
	out["networktype"] = strconv.Itoa(generator.NetworkTypeCode(op.NetworkType))
	out["networkclass"] = strconv.Itoa(generator.NetworkClass(op.NetworkType))
	out["phonetype"] = "1"
	out["cid"] = strconv.Itoa(rand.Intn(65535))
	out["lac"] = strconv.Itoa(rand.Intn(65535))
	if imsi, err := generator.GenIMSI(op.MCC, op.MNC); err == nil {
		out["subscriberid"] = imsi
	}
	if iccid, err := generator.GenSIMSerial(op.MCC, op.MNC); err == nil {
		out["simserialnumber"] = iccid
	}
	out["line1number"] = "+" + generator.CountryDialCode(iso) + "1" + fmt.Sprintf("%09d", rand.Intn(1000000000))
	out["_carrierRewritten"] = "1"
}
