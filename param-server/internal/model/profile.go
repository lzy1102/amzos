// Package model 定义数据结构
package model

import "encoding/json"

// Profile 机型指纹库条目（对应 profiles-database.json 的单条 profile）
// 注意：MongoDB 采集的原始数据存在 string/int 混合，所有数值字段统一用 json.Number 容错
type Profile struct {
	ProfileID        string         `json:"profileId"`
	DisplayName      string         `json:"displayName"`
	Source           string         `json:"source"`
	Build            Build          `json:"build"`
	Hardware         Hardware       `json:"hardware"`
	CPU              CPU            `json:"cpu"`
	BuildInfo        BuildFingerprint `json:"build_info"`
	Screen           Screen         `json:"screen"`
	HardwareFeatures HardwareFeatures `json:"hardware_features"`
	WifiOUI          string         `json:"wifi_oui"`
	TACCodes         []string       `json:"tac_codes"`
}

type Build struct {
	Model        string `json:"model"`
	Brand        string `json:"brand"`
	Manufacturer string `json:"manufacturer"`
	Device       string `json:"device"`
	Name         string `json:"name"`
	Board        string `json:"board"`
}

type Hardware struct {
	BootHardware    string `json:"boot_hardware"`
	Hardware        string `json:"hardware"`
	Bootloader      string `json:"bootloader"`
	BootloaderBuild string `json:"bootloader_build"`
}

type CPU struct {
	ABI          string `json:"abi"`
	Abilist      string `json:"abilist"`
	Abilist32    string `json:"abilist32"`
	Abilist64    string `json:"abilist64"`
	Arm64Features string `json:"arm64_features"`
	Arm64Variant string `json:"arm64_variant"`
	ArmFeatures  string `json:"arm_features"`
	ArmVariant   string `json:"arm_variant"`
}

type BuildFingerprint struct {
	Fingerprint        string      `json:"fingerprint"`
	DisplayID          string      `json:"display_id"`
	Description        string      `json:"description"`
	ID                 string      `json:"id"`
	Tags               string      `json:"tags"`
	Type               string      `json:"type"`
	Product            string      `json:"product"`
	User               string      `json:"user"`
	Host               string      `json:"host"`
	DateUTC            json.Number `json:"date_utc"`
	VersionCodename    string      `json:"version_codename"`
	VersionIncremental string      `json:"version_incremental"`
	VersionRelease     string      `json:"version_release"`
	VersionSDK         json.Number `json:"version_sdk"`
}

type Screen struct {
	LCDDensity json.Number `json:"lcd_density"`
	LayoutSize json.Number `json:"layout_size"`
}

type HardwareFeatures struct {
	Battery   Battery   `json:"battery"`
	Memory    Memory    `json:"memory"`
	DataBlock DataBlock `json:"data_block"`
	Sensors   []Sensor  `json:"sensors"`
}

type Battery struct {
	Technology     string      `json:"technology"`
	CapacityMah    json.Number `json:"capacity_mah"`
	TypicalVoltage json.Number `json:"typical_voltage,omitempty"`
	CapacitySource string      `json:"capacity_source,omitempty"`
}

type Memory struct {
	TotalBytes json.Number `json:"total_bytes"`
	TotalGB    json.Number `json:"total_gb"`
}

type DataBlock struct {
	TotalBytes json.Number `json:"total_bytes,omitempty"`
	TotalGB    json.Number `json:"total_gb,omitempty"`
	Raw        string      `json:"raw,omitempty"`
}

type Sensor struct {
	Name   string      `json:"name"`
	Type   json.Number `json:"type"`
	Vendor string      `json:"vendor"`
}

// ProfileDB profiles-database.json 顶层结构
type ProfileDB struct {
	Version     string    `json:"version"`
	Description string    `json:"description"`
	UpdatedAt   string    `json:"updated_at"`
	Profiles    []Profile `json:"profiles"`
}
