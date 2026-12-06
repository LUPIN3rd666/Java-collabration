"""独立读取实际 CSV，以 Decimal 重放现金/持仓并核验金额、挂单成交价、排名。
运行：python scripts/audit_csv.py exports/run-...（不修改原始 CSV）。
"""
import csv
import json
import sys
from collections import defaultdict
from decimal import Decimal, ROUND_HALF_UP
from pathlib import Path


def audit(folder):
    folder = Path(folder)
    assert (folder / 'COMPLETE.txt').is_file(), '不是完整成功导出的结果目录'

    def read(name):
        with (folder / name).open(encoding='utf-8-sig', newline='') as f:
            return list(csv.DictReader(f))

    accounts, positions, trades, order_rows, ranking, prices = [read(n + '.csv') for n in
        ('accounts', 'positions', 'trades', 'orders', 'ranking', 'prices')]
    assert len({a['account'] for a in accounts}) == len(accounts)
    orders = {o['order_id']: o for o in order_rows}
    assert len(orders) == len(order_rows), '重复订单号'
    assert len({t['trade_id'] for t in trades}) == len(trades), '重复成交号'
    cash = {a['account']: Decimal(a['initial_cash']) for a in accounts}
    shares = {(p['account'], p['symbol']): int(p['initial_quantity']) for p in positions}
    initial_cash = sum(cash.values())
    initial_shares = defaultdict(int)
    for (account, symbol), q in shares.items():
        initial_shares[symbol] += q
    fills = defaultdict(int)
    last = {p['symbol']: Decimal(p['initial_price']) for p in prices}
    turnover = Decimal(0)
    for t in trades:
        price, q, amount = Decimal(t['price']), int(t['quantity']), Decimal(t['amount'])
        assert q > 0 and price > 0 and price * q == amount, f"金额错误 {t['trade_id']}"
        buyer, seller, symbol = t['buyer'], t['seller'], t['symbol']
        assert buyer != seller, '自成交'
        buy, sell = orders[t['buy_order']], orders[t['sell_order']]
        assert buy['account'] == buyer and sell['account'] == seller
        assert buy['side'] == 'BUY' and sell['side'] == 'SELL'
        assert buy['symbol'] == sell['symbol'] == symbol
        resting = min((buy, sell), key=lambda o: int(o['sequence']))
        assert price == Decimal(resting['limit_price']), '未使用对手方挂单价格'
        assert resting.get('order_type', 'LIMIT') == 'LIMIT'
        if sell.get('order_type', 'LIMIT') == 'LIMIT': assert Decimal(sell['limit_price']) <= price
        if buy.get('order_type', 'LIMIT') == 'LIMIT': assert price <= Decimal(buy['limit_price'])
        cash[buyer] -= amount
        cash[seller] += amount
        shares[buyer, symbol] += q
        shares[seller, symbol] -= q
        assert cash[buyer] >= 0 and shares[seller, symbol] >= 0
        fills[t['buy_order']] += q
        fills[t['sell_order']] += q
        last[symbol] = price
        turnover += amount
    for o in order_rows:
        if o.get('order_type') == 'MARKET':
            assert not o['limit_price'] and (o['status'] == 'FILLED' or o['cancel_reason'])
        assert int(o['filled']) == fills[o['order_id']]
        assert int(o['quantity']) == int(o['filled']) + int(o['remaining'])
        assert o['status'] in ('CANCELLED', 'FILLED'), '结束后仍有活跃订单'
        if o['status'] == 'FILLED':
            assert int(o['remaining']) == 0
    market_value = defaultdict(Decimal)
    final_shares = defaultdict(int)
    for p in positions:
        account, symbol = p['account'], p['symbol']
        assert shares[account, symbol] == int(p['quantity']) == int(p['available'])
        assert int(p['frozen']) == 0
        assert Decimal(p['last_price']) == last[symbol]
        value = Decimal(p['quantity']) * last[symbol]
        assert value == Decimal(p['market_value'])
        market_value[account] += value
        final_shares[symbol] += int(p['quantity'])
    assert initial_shares == final_shares, '全市场股票不守恒'
    assert sum(cash.values()) == initial_cash, '全市场现金不守恒'
    scores = {}
    for a in accounts:
        account = a['account']
        assert cash[account] == Decimal(a['cash']) == Decimal(a['available_cash'])
        assert Decimal(a['frozen_cash']) == 0
        equity = cash[account] + market_value[account]
        assert equity == Decimal(a['equity'])
        if a['type'] != 'LIQUIDITY':
            pnl = equity - Decimal(a['initial_cash'])
            rate = (pnl / Decimal(a['initial_cash'])).quantize(Decimal('.0000000001'), rounding=ROUND_HALF_UP)
            assert pnl == Decimal(a['pnl']) and rate == Decimal(a['return_rate'])
            if a['type'] != 'RESERVE': scores[account] = (rate, equity, pnl)
        else:
            assert not a['pnl'] and not a['return_rate']
    expected = sorted(scores, key=lambda a: (-scores[a][0], a))
    assert [r['account'] for r in ranking] == expected
    for i, r in enumerate(ranking, 1):
        rate, equity, pnl = scores[r['account']]
        assert int(r['rank']) == i
        assert Decimal(r['return_rate']) == rate and Decimal(r['equity']) == equity and Decimal(r['pnl']) == pnl
    for p in prices:
        assert Decimal(p['last_price']) == last[p['symbol']]
    report = {'result': 'PASS', 'directory': str(folder.resolve()), 'orders': len(order_rows),
              'trades': len(trades), 'turnover': str(turnover), 'accounts': len(accounts),
              'ranked_accounts': len(ranking), 'market_cash': str(initial_cash),
              'shares_per_symbol': dict(final_shares), 'winner': expected[0],
              'checks': ['amounts', 'resting_order_price', 'fills', 'cash_replay', 'holdings_replay',
                         'no_self_trade', 'no_negative_assets', 'zero_frozen_at_end', 'conservation', 'equity', 'pnl', 'ranking']}
    return report


if __name__ == '__main__':
    result = audit(sys.argv[1])
    print(json.dumps(result, ensure_ascii=False, indent=2))
