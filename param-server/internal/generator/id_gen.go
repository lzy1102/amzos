package generator

import (
	"crypto/rand"
	"fmt"
	"math/big"
)

// Luhn 计算校验位
func luhnCheckDigit(number string) int {
	sum := 0
	// 从右往左，第 1 位是校验位，所以从第 2 位开始
	for i := len(number) - 1; i >= 0; i-- {
		d := int(number[i] - '0')
		// 偶数位（从 0 起算，原字符串倒数第 2/4/6... 位）翻倍
		if (len(number)-i)%2 == 1 {
			d *= 2
			if d > 9 {
				d -= 9
			}
		}
		sum += d
	}
	return (10 - sum%10) % 10
}

// GenIMEI 用 TAC 码生成完整 IMEI（15 位：6 TAC + 8 随机 + 1 校验位）
// 部分机型的 TAC 是 8 位，这里以 8 位 TAC 为准（前 8 位 + 6 位随机 + 1 校验位）
func GenIMEI(tac string) (string, error) {
	if len(tac) < 8 {
		return "", fmt.Errorf("invalid TAC length: %s", tac)
	}
	tac8 := tac[:8]
	// 6 位随机
	rand6 := make([]byte, 6)
	for i := range rand6 {
		n, err := rand.Int(rand.Reader, big.NewInt(10))
		if err != nil {
			return "", err
		}
		rand6[i] = byte('0' + n.Int64())
	}
	body := tac8 + string(rand6)
	check := luhnCheckDigit(body)
	return body + fmt.Sprintf("%d", check), nil
}

// GenMEID 14 位十六进制（前 8 位厂商码 + 5 位随机 + 1 校验位简化为随机）
// MEID 校验位算法与 IMEI 不同，这里简化处理
func GenMEID() (string, error) {
	const hex = "0123456789ABCDEF"
	out := make([]byte, 14)
	for i := range out {
		n, err := rand.Int(rand.Reader, big.NewInt(16))
		if err != nil {
			return "", err
		}
		out[i] = hex[n.Int64()]
	}
	return string(out), nil
}

// GenAndroidID 16 位十六进制
func GenAndroidID() (string, error) {
	const hex = "0123456789abcdef"
	out := make([]byte, 16)
	for i := range out {
		n, err := rand.Int(rand.Reader, big.NewInt(16))
		if err != nil {
			return "", err
		}
		out[i] = hex[n.Int64()]
	}
	return string(out), nil
}

// GenMAC 按 OUI 前缀生成 MAC 地址（格式 AA:BB:CC:DD:EE:FF）
func GenMAC(oui string) (string, error) {
	if len(oui) != 8 { // "AA:BB:CC"
		return "", fmt.Errorf("invalid OUI: %s", oui)
	}
	out := []byte(oui)
	for i := 0; i < 3; i++ {
		n, err := rand.Int(rand.Reader, big.NewInt(256))
		if err != nil {
			return "", err
		}
		out = append(out, ':')
		out = append(out, hexByte(byte(n.Int64()))...)
	}
	return string(out), nil
}

func hexByte(b byte) []byte {
	const hex = "0123456789ABCDEF"
	return []byte{hex[b>>4], hex[b&0x0F]}
}

// GenSerialno 生成 11 位字母数字序列号（Samsung 风格）或 8 位 hex（Pixel 风格）
// 这里统一生成 11 位大写字母数字
func GenSerialno() (string, error) {
	const chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
	out := make([]byte, 11)
	for i := range out {
		n, err := rand.Int(rand.Reader, big.NewInt(int64(len(chars))))
		if err != nil {
			return "", err
		}
		out[i] = chars[n.Int64()]
	}
	return string(out), nil
}

// GenSIMSerial ICCID（19-20 位）：89 + MCC(3) + MNC(2-3) + 随机 + 1 校验位
// 北美 MNC 是 3 位，其他地区通常是 2 位
func GenSIMSerial(mcc, mnc string) (string, error) {
	if len(mcc) != 3 || (len(mnc) != 2 && len(mnc) != 3) {
		return "", fmt.Errorf("invalid mcc/mnc: %s/%s", mcc, mnc)
	}
	body := "89" + mcc + mnc
	randLen := 12
	if len(mnc) == 3 {
		randLen = 11
	}
	for i := 0; i < randLen; i++ {
		n, err := rand.Int(rand.Reader, big.NewInt(10))
		if err != nil {
			return "", err
		}
		body += fmt.Sprintf("%d", n.Int64())
	}
	check := luhnCheckDigit(body)
	return body + fmt.Sprintf("%d", check), nil
}

// GenIMSI IMSI（14-15 位）：MCC(3) + MNC(2-3) + MSIN(剩余位数补齐到 15)
func GenIMSI(mcc, mnc string) (string, error) {
	if len(mcc) != 3 || (len(mnc) != 2 && len(mnc) != 3) {
		return "", fmt.Errorf("invalid mcc/mnc: %s/%s", mcc, mnc)
	}
	out := mcc + mnc
	// MSIN 长度 = 15 - len(MCC) - len(MNC)
	msinLen := 15 - len(mcc) - len(mnc)
	for i := 0; i < msinLen; i++ {
		n, err := rand.Int(rand.Reader, big.NewInt(10))
		if err != nil {
			return "", err
		}
		out += fmt.Sprintf("%d", n.Int64())
	}
	return out, nil
}

// GenDeviceID 16 位 hex（Build.getID()）
func GenDeviceID() (string, error) {
	const hex = "0123456789abcdef"
	out := make([]byte, 16)
	for i := range out {
		n, err := rand.Int(rand.Reader, big.NewInt(16))
		if err != nil {
			return "", err
		}
		out[i] = hex[n.Int64()]
	}
	return string(out), nil
}

// GenGAID 生成 Google Advertising ID（UUID v4 格式：xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx）
// GAID 由 GMS 提供，归因平台（AppsFlyer/Adjust/Singular 等）核心依赖。
// version=4，variant 高 2 位为 10（y ∈ {8,9,a,b}）。
func GenGAID() (string, error) {
	// 16 字节随机数
	b := make([]byte, 16)
	for i := range b {
		n, err := rand.Int(rand.Reader, big.NewInt(256))
		if err != nil {
			return "", err
		}
		b[i] = byte(n.Int64())
	}
	// version 4
	b[6] = (b[6] & 0x0F) | 0x40
	// variant 10xx
	b[8] = (b[8] & 0x3F) | 0x80
	return fmt.Sprintf("%x-%x-%x-%x-%x",
		b[0:4], b[4:6], b[6:8], b[8:10], b[10:16]), nil
}

