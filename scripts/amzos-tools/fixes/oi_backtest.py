"""
OI 策略独立回测

直接用 CCXT 拉数据，自己跑回测逻辑
"""
import ccxt
import pandas as pd
import numpy as np

okx = ccxt.okx()
pairs = ["BTC/USDT:USDT", "ETH/USDT:USDT", "SOL/USDT:USDT", "BNB/USDT:USDT", "XRP/USDT:USDT"]
CAPITAL = 1000
STAKE = 0.5

since = okx.parse8601("2026-01-01T00:00:00Z")
results = {}
all_trades = []

for pair in pairs:
    # 拉取 OHLCV + OI
    ohlcv = okx.fetch_ohlcv(pair, "1d", since, 200)
    price = pd.DataFrame(ohlcv, columns=["ts", "o", "h", "l", "c", "v"])
    price["date"] = pd.to_datetime(price["ts"], unit="ms").dt.date
    price["ret"] = price["c"].pct_change()

    oi_raw = okx.fetch_open_interest_history(pair, "1d", since, 200)
    oi = pd.DataFrame(oi_raw)
    oi["date"] = pd.to_datetime(oi["datetime"]).dt.date
    oi["oi_val"] = oi["openInterestValue"]
    oi["oi_chg"] = oi["oi_val"].pct_change()

    # 合并
    df = pd.merge(price, oi[["date", "oi_chg"]], on="date").dropna()
    df["ret_prev"] = df["ret"].shift(1)
    df["oi_chg_prev"] = df["oi_chg"].shift(1)

    # 回测
    position = 0  # 0=空, 1=多, -1=空
    entry_price = 0
    entry_date = None
    equity = [CAPITAL]
    trades = []

    for i in range(2, len(df)):
        row = df.iloc[i]
        ret_p = df.iloc[i - 1]["ret"]  # 前一天涨跌
        oi_p = df.iloc[i - 1]["oi_chg"]  # 前一天 OI 变化
        price_now = row["c"]

        # 平仓
        if position != 0:
            pnl_pct = (price_now - entry_price) / entry_price
            if position == -1:
                pnl_pct = -pnl_pct
            days_held = i - entry_idx

            # 持仓 3 天 / 止损 10% / 止盈 15%
            should_exit = (days_held >= 3 or pnl_pct <= -0.10 or pnl_pct >= 0.15)

            if should_exit:
                pnl = equity[-1] * STAKE * pnl_pct
                equity.append(equity[-1] + pnl)
                trades.append({
                    "pair": pair.split("/")[0],
                    "entry": entry_date,
                    "exit": row["date"],
                    "side": "LONG" if position == 1 else "SHORT",
                    "pnl_pct": pnl_pct * 100,
                    "exit_reason": "stop" if pnl_pct <= -0.10 else "target" if pnl_pct >= 0.15 else "time"
                })
                position = 0
            else:
                equity.append(equity[-1])

        # 入场
        if position == 0:
            if ret_p < 0 and oi_p > 0.02:
                position = 1
                entry_price = price_now
                entry_date = row["date"]
                entry_idx = i
                equity.append(equity[-1])
            elif ret_p < 0 and oi_p < -0.02:
                position = -1
                entry_price = price_now
                entry_date = row["date"]
                entry_idx = i
                equity.append(equity[-1])
            elif ret_p > 0 and oi_p > 0.02:
                position = 1
                entry_price = price_now
                entry_date = row["date"]
                entry_idx = i
                equity.append(equity[-1])
            elif ret_p > 0 and oi_p < -0.02:
                position = -1
                entry_price = price_now
                entry_date = row["date"]
                entry_idx = i
                equity.append(equity[-1])
            else:
                equity.append(equity[-1])

    if trades:
        tdf = pd.DataFrame(trades)
        final = equity[-1]
        ret_pct = (final / CAPITAL - 1) * 100
        wins = (tdf["pnl_pct"] > 0).sum()
        total = len(tdf)
        results[pair.split("/")[0]] = {
            "trades": total,
            "wins": wins,
            "wr": wins / total * 100 if total else 0,
            "return": ret_pct,
            "avg_pnl": tdf["pnl_pct"].mean() if total else 0,
            "equity": equity
        }
        all_trades.extend(trades)
        print(f"{pair.split('/')[0]}: {total}trades, WR={wins/total*100:.0f}%, "
              f"avg PnL={tdf['pnl_pct'].mean():.2f}%, return={ret_pct:.1f}%")

# 汇总
print("\n" + "=" * 50)
all = pd.DataFrame(all_trades)
total = len(all)
wins = (all["pnl_pct"] > 0).sum()
print(f"汇总: {total} trades, WR={wins/total*100:.0f}%, "
      f"avg PnL={all['pnl_pct'].mean():.2f}%")

# 计算组合收益（假设等权分配）
if results:
    combined_equity = np.zeros(len(equity))
    for r in results.values():
        eq = np.array(r["equity"])
        combined_equity += eq / len(results)
    final_comb = combined_equity[-1]
    print(f"等权组合: {CAPITAL} → {final_comb:.0f} ({(final_comb/CAPITAL-1)*100:.1f}%)")
