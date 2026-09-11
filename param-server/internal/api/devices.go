package api

import (
	"net/http"
	"strings"

	"github.com/gin-gonic/gin"

	"param-server/internal/devpool"
)

// registerDevices 真机设备库路由
func (h *Handler) registerDevices(v1 *gin.RouterGroup) {
	v1.GET("/devices/count", h.deviceCount)
	v1.GET("/devices/templates", h.deviceTemplates)
	v1.GET("/devices/random", h.deviceRandom)
	v1.GET("/devices/next", h.deviceNext)
	v1.GET("/devices/by-android-id/:id", h.deviceByAndroidID)
	v1.GET("/devices/by-imei/:imei", h.deviceByIMEI)
}

func (h *Handler) requirePool(c *gin.Context) *devpool.Pool {
	if h.pool == nil {
		c.JSON(http.StatusServiceUnavailable, gin.H{"error": "device pool not loaded"})
		return nil
	}
	return h.pool
}

func (h *Handler) deviceCount(c *gin.Context) {
	p := h.requirePool(c)
	if p == nil {
		return
	}
	issued, _ := h.store.DeviceIssuedCount()
	c.JSON(http.StatusOK, gin.H{
		"total":     p.Count(),
		"issued":    issued,
		"templates": len(p.Templates()),
	})
}

func (h *Handler) deviceTemplates(c *gin.Context) {
	p := h.requirePool(c)
	if p == nil {
		return
	}
	issuedMap, _ := h.store.DeviceIssuedCountByTemplate()
	type tpl struct {
		Template string `json:"template"`
		Total    int    `json:"total"`
		Issued   int64  `json:"issued"`
	}
	out := make([]tpl, 0)
	for k, n := range p.TemplateCounts() {
		out = append(out, tpl{Template: k, Total: n, Issued: issuedMap[k]})
	}
	c.JSON(http.StatusOK, gin.H{"total": len(out), "templates": out})
}

func (h *Handler) deviceRandom(c *gin.Context) {
	p := h.requirePool(c)
	if p == nil {
		return
	}
	tmpl := c.Query("template")
	var d *devpool.Device
	if tmpl != "" {
		d = p.RandomFromTemplate(tmpl)
	} else {
		d = p.Random()
	}
	h.respondDevice(c, d)
}

func (h *Handler) deviceByAndroidID(c *gin.Context) {
	p := h.requirePool(c)
	if p == nil {
		return
	}
	h.respondDevice(c, p.ByAndroidID(c.Param("id")))
}

func (h *Handler) deviceByIMEI(c *gin.Context) {
	p := h.requirePool(c)
	if p == nil {
		return
	}
	h.respondDevice(c, p.ByIMEI(c.Param("imei")))
}

func (h *Handler) deviceNext(c *gin.Context) {
	p := h.requirePool(c)
	if p == nil {
		return
	}
	issuedTo := c.Query("issuedTo")
	tmpl := c.Query("template")
	androidID := c.Query("androidId")
	imei := c.Query("imei")
	allowReuse := c.DefaultQuery("allowReuse", "0") == "1"
	matchCountry := c.DefaultQuery("matchCountry", "0") == "1"

	// matchCountry=1：优先取网络国家与 IP / country 一致的设备
	countryFilter := ""
	if matchCountry {
		if ip := strings.TrimSpace(c.Query("ip")); ip != "" && h.geo != nil {
			if l, err := h.geo.Lookup(ip); err == nil {
				countryFilter = strings.ToLower(l.CountryISO)
			}
		}
		if countryFilter == "" && c.Query("country") != "" {
			countryFilter = strings.ToLower(strings.TrimSpace(c.Query("country")))
		}
	}

	var d *devpool.Device
	switch {
	case androidID != "":
		d = p.ByAndroidID(androidID)
	case imei != "":
		d = p.ByIMEI(imei)
	case tmpl != "":
		d = p.NextUnissuedFiltered(h.store.DeviceIssued, tmpl, countryFilter, 500)
	default:
		d = p.NextUnissuedFiltered(h.store.DeviceIssued, "", countryFilter, 500)
	}
	if d == nil {
		c.JSON(http.StatusNotFound, gin.H{"error": "no matching device"})
		return
	}
	if !allowReuse && h.store.DeviceIssued(d.AndroidID) {
		c.JSON(http.StatusConflict, gin.H{
			"error":      "device already issued",
			"android_id": d.AndroidID,
		})
		return
	}
	if err := h.store.RecordDevice(d.AndroidID, d.IMEI, d.Template, issuedTo); err != nil {
		c.JSON(http.StatusInternalServerError, gin.H{"error": err.Error()})
		return
	}
	c.JSON(http.StatusOK, h.enrichDevice(c, d))
}

func (h *Handler) respondDevice(c *gin.Context, d *devpool.Device) {
	if d == nil {
		c.JSON(http.StatusNotFound, gin.H{"error": "device not found"})
		return
	}
	c.JSON(http.StatusOK, h.enrichDevice(c, d))
}
