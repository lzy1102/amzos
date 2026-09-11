// Package api HTTP API 层
package api

import (
	"encoding/json"
	"fmt"
	"net"
	"net/http"
	"strconv"
	"strings"

	"github.com/gin-gonic/gin"

	"param-server/internal/devpool"
	"param-server/internal/generator"
	"param-server/internal/geoip"
	"param-server/internal/model"
	"param-server/internal/store"
)

// Handler API 处理器
type Handler struct {
	gen   *generator.Generator
	store *store.Store
	pool  *devpool.Pool
	geo   *geoip.Lookup
}

// New 创建 API Handler
func New(gen *generator.Generator, s *store.Store, pool *devpool.Pool, geo *geoip.Lookup) *Handler {
	return &Handler{gen: gen, store: s, pool: pool, geo: geo}
}

// Register 注册路由
func (h *Handler) Register(r *gin.Engine, apiKey string) {
	// APIKey 中间件
	r.Use(func(c *gin.Context) {
		// 健康检查不校验
		if c.Request.URL.Path == "/api/v1/health" {
			c.Next()
			return
		}
		provided := c.GetHeader("X-API-Key")
		if provided == "" {
			// 兼容 Bearer 头
			auth := c.GetHeader("Authorization")
			if strings.HasPrefix(auth, "Bearer ") {
				provided = strings.TrimPrefix(auth, "Bearer ")
			}
		}
		if provided != apiKey {
			c.AbortWithStatusJSON(http.StatusUnauthorized, gin.H{"error": "invalid api key"})
			return
		}
		c.Next()
	})

	v1 := r.Group("/api/v1")
	{
		v1.GET("/health", h.health)
		v1.GET("/models", h.listModels)
		v1.GET("/countries", h.listCountries)
		v1.GET("/profiles/random", h.generateRandom)
		v1.POST("/profiles/batch", h.generateBatch)
		v1.POST("/profiles/upload", h.uploadProfile)
		v1.POST("/validate", h.validate)
		v1.GET("/issued", h.listIssued)
		h.registerDevices(v1)
	}
}

// --- 端点实现 ---

func (h *Handler) health(c *gin.Context) {
	count, _ := h.store.Count()
	c.JSON(http.StatusOK, gin.H{
		"status":      "ok",
		"issued_count": count,
	})
}

func (h *Handler) listModels(c *gin.Context) {
	profiles := h.gen.ListProfiles()
	// 仅返回精简信息
	out := make([]gin.H, 0, len(profiles))
	for _, p := range profiles {
		out = append(out, gin.H{
			"profileId":   p.ProfileID,
			"displayName": p.DisplayName,
			"brand":       p.Build.Brand,
			"model":       p.Build.Model,
			"device":      p.Build.Device,
		})
	}
	c.JSON(http.StatusOK, gin.H{
		"total":   len(out),
		"models":  out,
	})
}

func (h *Handler) listCountries(c *gin.Context) {
	countries := h.gen.ListCountries()
	out := make([]gin.H, 0, len(countries))
	for _, c2 := range countries {
		out = append(out, gin.H{
			"iso":      c2.ISO,
			"name":     c2.Name,
			"timezone": c2.Timezone,
			"operators": len(c2.Operators),
		})
	}
	c.JSON(http.StatusOK, gin.H{
		"total":     len(out),
		"countries": out,
	})
}

func (h *Handler) generateRandom(c *gin.Context) {
	opt := generator.GenerateOption{
		ProfileID: c.Query("profileId"),
		Country:   c.DefaultQuery("country", "us"),
		IssuedTo:  c.Query("issuedTo"),
		IP:        c.Query("ip"), // 显式 ?ip= 优先级最高
	}

	// 自动 IP 兜底：未传 ?ip= 时，自动取请求方公网 IP（?autoIP=0 可禁用）
	// 适用场景：PC 与设备共享同一代理出口，调用方零配置
	// 不适用场景：PC 与设备代理分离，应显式传 ?ip=<设备代理IP>
	// 内网/loopback IP 会被跳过，自动回退到 country 参数
	autoIP := c.DefaultQuery("autoIP", "1")
	if opt.IP == "" && autoIP == "1" {
		if clientIP := c.ClientIP(); clientIP != "" {
			ip := net.ParseIP(strings.TrimSpace(clientIP))
			if ip != nil && !ip.IsPrivate() && !ip.IsLoopback() && !ip.IsUnspecified() {
				opt.IP = clientIP
			}
		}
	}

	// 可选经纬度覆盖：lat=37.7749&lon=-122.4194（与 ip 互斥，ip 优先）
	if latStr := c.Query("lat"); latStr != "" {
		if lat, err := strconv.ParseFloat(latStr, 64); err == nil {
			opt.Latitude = &lat
		}
	}
	if lonStr := c.Query("lon"); lonStr != "" {
		if lon, err := strconv.ParseFloat(lonStr, 64); err == nil {
			opt.Longitude = &lon
		}
	}
	params, err := h.gen.Generate(opt)
	if err != nil {
		c.JSON(http.StatusInternalServerError, gin.H{"error": err.Error()})
		return
	}
	c.JSON(http.StatusOK, params)
}

// BatchRequest 批量生成请求
type BatchRequest struct {
	Count     int      `json:"count" binding:"required,min=1,max=100"`
	ProfileID string   `json:"profileId"`
	Country   string   `json:"country"`
	IssuedTo  string   `json:"issuedTo"`
	IP        string   `json:"ip"` // 优先级最高，通过 mmdb 派生国家/坐标/时区
	Latitude  *float64 `json:"lat"` // 可选纬度覆盖，省略则国家范围内随机
	Longitude *float64 `json:"lon"` // 可选经度覆盖，省略则国家范围内随机
}

func (h *Handler) generateBatch(c *gin.Context) {
	var req BatchRequest
	if err := c.ShouldBindJSON(&req); err != nil {
		c.JSON(http.StatusBadRequest, gin.H{"error": err.Error()})
		return
	}

	results := make([]*model.Params, 0, req.Count)
	errors := make([]gin.H, 0)
	for i := 0; i < req.Count; i++ {
		opt := generator.GenerateOption{
			ProfileID: req.ProfileID,
			Country:   req.Country,
			IssuedTo:  req.IssuedTo,
			IP:        req.IP,
			Latitude:  req.Latitude,
			Longitude: req.Longitude,
		}
		p, err := h.gen.Generate(opt)
		if err != nil {
			errors = append(errors, gin.H{"index": i, "error": err.Error()})
			continue
		}
		results = append(results, p)
	}

	c.JSON(http.StatusOK, gin.H{
		"requested": req.Count,
		"success":   len(results),
		"failed":    len(errors),
		"params":    results,
		"errors":    errors,
	})
}

// ValidateRequest 校验请求
type ValidateRequest struct {
	Params *model.Params `json:"params" binding:"required"`
}

func (h *Handler) validate(c *gin.Context) {
	var req ValidateRequest
	if err := c.ShouldBindJSON(&req); err != nil {
		c.JSON(http.StatusBadRequest, gin.H{"error": err.Error()})
		return
	}
	// 用生成器的 Validate（通过反射或类型断言调用）
	// 这里用一个简单方式：直接调用包级 Validate
	// 为避免循环依赖，校验逻辑复制简化版
	err := validateParams(req.Params)
	if err != nil {
		c.JSON(http.StatusOK, gin.H{
			"valid": false,
			"error": err.Error(),
		})
		return
	}
	c.JSON(http.StatusOK, gin.H{"valid": true})
}

func (h *Handler) listIssued(c *gin.Context) {
	limit := 100
	profileID := c.Query("profileId")
	var records []model.IssuedRecord
	var err error
	if profileID != "" {
		records, err = h.store.ListByProfile(profileID, limit)
	} else {
		records, err = h.store.ListRecent(limit)
	}
	if err != nil {
		c.JSON(http.StatusInternalServerError, gin.H{"error": err.Error()})
		return
	}
	c.JSON(http.StatusOK, gin.H{
		"total":   len(records),
		"records": records,
	})
}

// UploadProfileRequest 采集 App 上传请求
type UploadProfileRequest struct {
	ProfileID string `json:"profileId" binding:"required"`
	// 完整的 Profile 结构（采集 App 直接构造）
	Profile model.Profile `json:"profile" binding:"required"`
}

// uploadProfile 接收采集 App 上传的真机 profile
// POST /api/v1/profiles/upload
// 1. 校验 profileId 与 profile.ProfileID 一致
// 2. 追加到内存指纹库（运行时可生成参数）
// 3. 持久化到 SQLite（重启后可重新加载，未来扩展）
func (h *Handler) uploadProfile(c *gin.Context) {
	var req UploadProfileRequest
	if err := c.ShouldBindJSON(&req); err != nil {
		c.JSON(http.StatusBadRequest, gin.H{"error": err.Error()})
		return
	}
	if req.ProfileID != req.Profile.ProfileID {
		c.JSON(http.StatusBadRequest, gin.H{"error": "profileId 与 profile.ProfileID 不一致"})
		return
	}

	// 简单校验关键字段
	p := req.Profile
	if p.Build.Brand == "" || p.Build.Model == "" || p.BuildInfo.Fingerprint == "" {
		c.JSON(http.StatusBadRequest, gin.H{"error": "缺少必要字段: brand/model/fingerprint"})
		return
	}

	// 标记来源
	if p.Source == "" {
		p.Source = "real_device_uploaded"
	}

	// 加入内存指纹库
	added := h.gen.AddProfile(p)

	// 持久化到 SQLite
	jsonBlob, _ := json.Marshal(p)
	if err := h.store.SaveUploadedProfile(p.ProfileID, string(jsonBlob)); err != nil {
		c.JSON(http.StatusInternalServerError, gin.H{"error": "persist failed: " + err.Error()})
		return
	}

	c.JSON(http.StatusOK, gin.H{
		"profileId":     p.ProfileID,
		"added":         added, // true=新增, false=更新已有
		"total_profiles": h.gen.ProfileCount(),
		"status":        "ok",
	})
}

// validateParams 参数自洽校验（独立实现，避免循环依赖）
func validateParams(p *model.Params) error {
	if p.SIMCountryISO != p.NetworkCountryISO {
		return errFmt("SIM country (%s) != network country (%s)", p.SIMCountryISO, p.NetworkCountryISO)
	}
	if p.SIMOperator != p.NetworkOperator {
		return errFmt("SIM operator (%s) != network operator (%s)", p.SIMOperator, p.NetworkOperator)
	}
	if p.MCCMNC != p.SIMOperator {
		return errFmt("MCCMNC (%s) != SIM operator (%s)", p.MCCMNC, p.SIMOperator)
	}
	if p.Serialno != p.BootSerialno {
		return errFmt("serialno (%s) != boot.serialno (%s)", p.Serialno, p.BootSerialno)
	}
	if p.BuildTags != "release-keys" {
		return errFmt("build.tags (%s) != release-keys", p.BuildTags)
	}
	if p.BuildType != "user" {
		return errFmt("build.type (%s) != user", p.BuildType)
	}
	if len(p.IMEI) != 15 {
		return errFmt("IMEI length invalid: %s", p.IMEI)
	}
	return nil
}

func errFmt(format string, args ...interface{}) error {
	return fmt.Errorf(format, args...)
}
