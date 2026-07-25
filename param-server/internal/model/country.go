package model

// Country 国家/运营商信息（countries.json）
type Country struct {
	ISO          string  `json:"iso"`           // 国家码（us/cn/jp）
	Name         string  `json:"name"`          // 国家名
	LatMin       float64 `json:"lat_min"`       // 纬度范围最小值
	LatMax       float64 `json:"lat_max"`
	LonMin       float64 `json:"lon_min"`       // 经度范围最小值
	LonMax       float64 `json:"lon_max"`
	Timezone     string  `json:"timezone"`      // IANA 时区（Asia/Shanghai）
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
