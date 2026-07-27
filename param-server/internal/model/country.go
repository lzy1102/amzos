package model

// Country 国家/运营商信息（countries.json）
type Country struct {
	ISO          string  `json:"iso"`           // 国家码（us/cn/jp）
	Name         string  `json:"name"`          // 国家名
	LatMin       float64 `json:"lat_min"`       // 纬度范围最小值
	LatMax       float64 `json:"lat_max"`
	LonMin       float64 `json:"lon_min"`       // 经度范围最小值
	LonMax       float64 `json:"lon_max"`
	Timezone     string  `json:"timezone"`      // IANA 时区（Asia/Shanghai）—— 兜底用，IP 查询时优先用 mmdb 返回的精确时区
	Language     string  `json:"language"`      // 主要语言代码（en/zh/ja/ko/de/fr/...）
	LocaleCountry string `json:"locale_country"` // Locale 国家码（大写，US/CN/JP/...）
	Operators    []Operator `json:"operators"`
}

// Operator 运营商
type Operator struct {
	MCC         string `json:"mcc"`           // 移动国家码
	MNC         string `json:"mnc"`           // 移动网络码
	Name        string `json:"name"`          // 运营商名
	NetworkType string `json:"network_type"`  // LTE/NR/GSM
}

// CountryDB countries.json 顶层
type CountryDB struct {
	Countries []Country `json:"countries"`
}
