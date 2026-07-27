package model

// Params 完整的 75 项改机参数（下发到手机端）
type Params struct {
	// Build 属性（6 项）
	ProductModel        string `json:"ro.product.model"`
	ProductBrand        string `json:"ro.product.brand"`
	ProductManufacturer string `json:"ro.product.manufacturer"`
	ProductDevice       string `json:"ro.product.device"`
	ProductName         string `json:"ro.product.name"`
	ProductBoard        string `json:"ro.product.board"`

	// 构建信息（13 项）
	BuildFingerprint        string `json:"ro.build.fingerprint"`
	BuildDisplayID          string `json:"ro.build.display.id"`
	BuildDescription        string `json:"ro.build.description"`
	BuildID                 string `json:"ro.build.id"`
	BuildTags               string `json:"ro.build.tags"`
	BuildType               string `json:"ro.build.type"`
	BuildProduct            string `json:"ro.build.product"`
	BuildUser               string `json:"ro.build.user"`
	BuildHost               string `json:"ro.build.host"`
	BuildDateUTC            int64  `json:"ro.build.date.utc"`
	BuildVersionCodename    string `json:"ro.build.version.codename"`
	BuildVersionIncremental string `json:"ro.build.version.incremental"`
	BuildVersionRelease     string `json:"ro.build.version.release"`
	BuildVersionSDK         int    `json:"ro.build.version.sdk"`

	// bootimage（1 项）
	BootimageBuildDateUTC int64 `json:"ro.bootimage.build.date.utc"`

	// 硬件信息（4 项）
	BootHardware    string `json:"ro.boot.hardware"`
	Hardware        string `json:"ro.hardware"`
	Bootloader      string `json:"ro.bootloader"`
	BuildBootloader string `json:"ro.build.bootloader"`

	// CPU 架构（7 项）
	ProductCPUAbi       string `json:"ro.product.cpu.abi"`
	ProductCPUAbilist   string `json:"ro.product.cpu.abilist"`
	ProductCPUAbilist32 string `json:"ro.product.cpu.abilist32"`
	ProductCPUAbilist64 string `json:"ro.product.cpu.abilist64"`
	Arm64Features       string `json:"arm64_features"`
	Arm64Variant        string `json:"arm64_variant"`
	ArmFeatures         string `json:"arm_features"`
	ArmVariant          string `json:"arm_variant"`

	// 序列号（2 项）
	Serialno     string `json:"ro.serialno"`
	BootSerialno string `json:"ro.boot.serialno"`

	// 设备 ID（1 项）
	DeviceID string `json:"device_id"`

	// 屏幕（2 项）
	SFLCDDensity     int `json:"ro.sf.lcd_density"`
	ScreenLayoutSize int `json:"screen_layout_size"`

	// SIM 卡（6 项）
	SIMCountryISO   string `json:"simcountryiso"`
	SIMOperator     string `json:"simoperator"`
	SIMOperatorName string `json:"simoperatorname"`
	SIMSerialNumber string `json:"simserialnumber"`
	SIMState        int    `json:"simstate"`
	SubscriberID    string `json:"subscriberid"`

	// 网络环境（10 项）
	NetworkClass        int    `json:"networkclass"`
	NetworkCountryISO   string `json:"networkcountryiso"`
	NetworkOperator     string `json:"networkoperator"`
	NetworkOperatorName string `json:"networkoperatorname"`
	NetworkType         int    `json:"networktype"`
	NetworkTypeName     string `json:"networktypename"`
	PhoneType           int    `json:"phonetype"`
	CID                 string `json:"cid"`
	LAC                 string `json:"lac"`
	MCCMNC              string `json:"mcc_mnc"`

	// 电话标识（4 项）
	IMEI        string `json:"imei"`
	IMEI2       string `json:"imei2"`
	MEID        string `json:"meid"`
	Line1Number string `json:"line1number"`

	// WiFi（3 项）
	WifiMacAddress string `json:"wifi_mac"`
	WifiSSID       string `json:"wifi_ssid"`
	WifiBSSID      string `json:"wifi_bssid"`

	// 蓝牙（2 项）
	BTMACAddress string `json:"bt_mac"`
	BTName       string `json:"bt_name"`

	// 位置（2 项）
	Latitude  float64 `json:"latitude"`
	Longitude float64 `json:"longitude"`

	// 文化标识（3 项，由代理 IP 经 mmdb 派生，与坐标自洽）
	Timezone      string `json:"timezone"`       // IANA 时区（America/Los_Angeles）
	Language      string `json:"language"`        // 主要语言代码（en/zh/ja/...）
	LocaleCountry string `json:"locale_country"`  // Locale 国家码（大写，US/CN/...）

	// ANDROID_ID（1 项）
	AndroidID string `json:"android_id"`

	// GAID（1 项，归因平台核心依赖）
	Gaid string `json:"gaid"`

	// 硬件特征（9 项，部分派生自 profile）
	BatteryTechnology     string  `json:"battery_technology"`
	BatteryCapacityMah    int     `json:"battery_capacity_mah"`
	BatteryCapacitySource string  `json:"battery_capacity_source"`
	MemoryTotalGB         float64 `json:"memory_total_gb"`
	DataBlockTotalGB      float64 `json:"data_block_total_gb"`
	BootTime              int64   `json:"boot_time"`
	Rotation              int     `json:"rotation"`
	MockLocation          bool    `json:"mock_location"`
	KernelQEMU            bool    `json:"kernel_qemu"`
	VMNativeBridge        bool    `json:"vm_native_bridge"`

	// 元数据
	ProfileID   string `json:"_profileId"`
	Country     string `json:"_country"`
	GeneratedAt string `json:"_generatedAt"`
	Checksum    string `json:"_checksum"`
}

// IssuedRecord 已下发参数记录（SQLite 存储用）
type IssuedRecord struct {
	ID        int64  `json:"id"`
	ParamHash string `json:"param_hash"`
	Serialno  string `json:"serialno"`
	IMEI      string `json:"imei"`
	AndroidID string `json:"android_id"`
	WifiMAC   string `json:"wifi_mac"`
	BTMAC     string `json:"bt_mac"`
	ProfileID string `json:"profile_id"`
	Country   string `json:"country"`
	IssuedAt  string `json:"issued_at"`
	IssuedTo  string `json:"issued_to"`
}
