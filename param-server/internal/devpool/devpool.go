// Package devpool 真机设备库：加载 deviceinfo-sim-10000.json，
// 转换为手机端 /create 可直接使用的扁平改机参数，并提供取号索引。
package devpool

import (
	"crypto/sha256"
	"encoding/hex"
	"encoding/json"
	"fmt"
	"math/rand"
	"os"
	"sort"
	"strings"
	"time"
)

// Device 一台真机的改机参数
type Device struct {
	AndroidID string
	IMEI      string
	Template  string
	Params    map[string]string
}

// Pool 设备池（含索引）
type Pool struct {
	devices     []*Device
	byAndroidID map[string]*Device
	byIMEI      map[string]*Device
	byTemplate  map[string][]*Device
}

type rawItem struct {
	Success bool                   `json:"success"`
	Data    map[string]interface{} `json:"data"`
}

type rawFile struct {
	Count int       `json:"count"`
	Items []rawItem `json:"items"`
}

// 同名直传字段
var sameKeys = []string{
	"ro.product.model", "ro.product.brand", "ro.product.manufacturer",
	"ro.product.device", "ro.product.name", "ro.product.board",
	"ro.build.fingerprint", "ro.build.display.id", "ro.build.id",
	"ro.build.tags", "ro.build.type", "ro.build.user", "ro.build.host",
	"ro.build.version.release", "ro.build.version.sdk",
	"ro.build.version.incremental", "ro.hardware", "ro.serialno",
	"android_id", "imei", "gaid", "device_id",
}

// fake* -> 手机端键名
var fakeMap = map[string]string{
	"fakemeid":                "meid",
	"fakesubscriberid":        "subscriberid",
	"fakesimserialnumber":     "simserialnumber",
	"fakeline1number":         "line1number",
	"fakemacaddress":          "wifi_mac",
	"fakebssid":               "wifi_bssid",
	"fakessid":                "wifi_ssid",
	"fakebtmacaddress":        "bt_mac",
	"fakebtname":              "bt_name",
	"fakenetworkoperator":     "networkoperator",
	"fakenetworkoperatorname": "networkoperatorname",
	"fakenetworkcountryiso":   "networkcountryiso",
	"fakesimoperator":         "simoperator",
	"fakesimoperatorname":     "simoperatorname",
	"fakesimcountryiso":       "simcountryiso",
	"fakecid":                 "cid",
	"fakelac":                 "lac",
	"fakenetworkclass":        "networkclass",
	"fakenetworktype":         "networktype",
	"fakenetworktypename":     "networktypename",
	"fakephonetype":           "phonetype",
	"fakesimstate":            "simstate",
}

func str(v interface{}) string {
	if v == nil {
		return ""
	}
	switch t := v.(type) {
	case string:
		return t
	case json.Number:
		return t.String()
	case float64:
		if t == float64(int64(t)) {
			return fmt.Sprintf("%d", int64(t))
		}
		return fmt.Sprintf("%v", t)
	case bool:
		return fmt.Sprintf("%v", t)
	default:
		return fmt.Sprintf("%v", t)
	}
}

func put(m map[string]string, k, v string) {
	if v == "" || len(v) > 91 { // 属性值上限 91 字节，超长跳过
		return
	}
	m[k] = v
}

func convert(data map[string]interface{}) (map[string]string, string, string, string) {
	m := make(map[string]string, 48)
	for _, k := range sameKeys {
		put(m, k, str(data[k]))
	}
	if m["ro.serialno"] != "" {
		put(m, "ro.boot.serialno", m["ro.serialno"])
	}
	if m["ro.hardware"] != "" {
		put(m, "ro.boot.hardware", m["ro.hardware"])
	}
	if m["ro.product.device"] != "" {
		put(m, "ro.build.product", m["ro.product.device"])
	}
	for src, dst := range fakeMap {
		put(m, dst, str(data[src]))
	}
	if mcc, mnc := str(data["fakemcc"]), str(data["fakemnc"]); mcc != "" && mnc != "" {
		put(m, "mcc_mnc", mcc+mnc)
	}
	tmpl := str(data["templateId"])
	androidID := m["android_id"]
	imei := m["imei"]
	if androidID != "" {
		put(m, "_profileId", "dev_"+androidID)
	}
	if c := strings.ToLower(m["networkcountryiso"]); c != "" {
		put(m, "_country", c)
	}
	put(m, "_generatedAt", time.Now().UTC().Format(time.RFC3339))
	put(m, "_source", "deviceinfo_sim_10000")
	if tmpl != "" {
		put(m, "_templateId", tmpl)
	}
	// 自洽校验用 checksum（模仿 param-server 生成格式）
	keys := make([]string, 0, len(m))
	for k := range m {
		if !strings.HasPrefix(k, "_") {
			keys = append(keys, k)
		}
	}
	sort.Strings(keys)
	h := sha256.New()
	for _, k := range keys {
		h.Write([]byte(k))
		h.Write([]byte("="))
		h.Write([]byte(m[k]))
		h.Write([]byte(";"))
	}
	put(m, "_checksum", hex.EncodeToString(h.Sum(nil)))
	return m, androidID, imei, tmpl
}

// Load 加载设备库文件
func Load(path string) (*Pool, error) {
	f, err := os.Open(path)
	if err != nil {
		return nil, err
	}
	defer f.Close()

	var rf rawFile
	dec := json.NewDecoder(f)
	dec.UseNumber()
	if err := dec.Decode(&rf); err != nil {
		return nil, fmt.Errorf("decode device file: %w", err)
	}

	p := &Pool{
		byAndroidID: map[string]*Device{},
		byIMEI:      map[string]*Device{},
		byTemplate:  map[string][]*Device{},
	}
	for _, it := range rf.Items {
		if !it.Success || it.Data == nil {
			continue
		}
		params, aid, imei, tmpl := convert(it.Data)
		if aid == "" || len(params) == 0 {
			continue
		}
		d := &Device{AndroidID: aid, IMEI: imei, Template: tmpl, Params: params}
		p.devices = append(p.devices, d)
		if _, ok := p.byAndroidID[aid]; !ok {
			p.byAndroidID[aid] = d
		}
		if imei != "" {
			if _, ok := p.byIMEI[imei]; !ok {
				p.byIMEI[imei] = d
			}
		}
		if tmpl != "" {
			p.byTemplate[tmpl] = append(p.byTemplate[tmpl], d)
		}
	}
	return p, nil
}

// Count 设备总数
func (p *Pool) Count() int { return len(p.devices) }

// Random 随机一台
func (p *Pool) Random() *Device {
	if len(p.devices) == 0 {
		return nil
	}
	return p.devices[rand.Intn(len(p.devices))]
}

// ByAndroidID 按 android_id 查
func (p *Pool) ByAndroidID(id string) *Device { return p.byAndroidID[id] }

// ByIMEI 按 imei 查
func (p *Pool) ByIMEI(imei string) *Device { return p.byIMEI[imei] }

// Templates 所有任务模板 ID（排序）
func (p *Pool) Templates() []string {
	out := make([]string, 0, len(p.byTemplate))
	for k := range p.byTemplate {
		out = append(out, k)
	}
	sort.Strings(out)
	return out
}

// TemplateCounts 每个模板的设备数
func (p *Pool) TemplateCounts() map[string]int {
	out := make(map[string]int, len(p.byTemplate))
	for k, v := range p.byTemplate {
		out[k] = len(v)
	}
	return out
}

// RandomFromTemplate 模板内随机一台
func (p *Pool) RandomFromTemplate(tmpl string) *Device {
	list := p.byTemplate[tmpl]
	if len(list) == 0 {
		return nil
	}
	return list[rand.Intn(len(list))]
}

// NextUnissued 取一台未发放的设备（可选模板过滤，最多尝试 maxTries 次）
func (p *Pool) NextUnissued(isIssued func(string) bool, tmpl string, maxTries int) *Device {
	if p.Count() == 0 {
		return nil
	}
	total := p.Count()
	if tmpl != "" {
		total = len(p.byTemplate[tmpl])
	}
	if total == 0 {
		return nil
	}
	if maxTries > total {
		maxTries = total
	}
	for i := 0; i < maxTries; i++ {
		var d *Device
		if tmpl != "" {
			d = p.RandomFromTemplate(tmpl)
		} else {
			d = p.Random()
		}
		if d != nil && !isIssued(d.AndroidID) {
			return d
		}
	}
	return nil
}

// NextUnissuedFiltered 取一台未发放设备；country 非空时优先取网络国家匹配的
func (p *Pool) NextUnissuedFiltered(isIssued func(string) bool, tmpl, country string, maxTries int) *Device {
	country = strings.ToLower(strings.TrimSpace(country))
	if country == "" {
		return p.NextUnissued(isIssued, tmpl, maxTries)
	}
	var candidates []*Device
	if tmpl != "" {
		candidates = p.byTemplate[tmpl]
	} else {
		candidates = p.devices
	}
	if len(candidates) == 0 {
		return nil
	}
	start := rand.Intn(len(candidates))
	for i := 0; i < len(candidates); i++ {
		d := candidates[(start+i)%len(candidates)]
		if strings.ToLower(d.Params["networkcountryiso"]) != country {
			continue
		}
		if !isIssued(d.AndroidID) {
			return d
		}
	}
	return nil
}
