export type BoardSlot = {
  slot: number; priceRaw: string | null; priceObservedAt: number | null;
  stock: number | null; work: number | null; inventoryObservedAt: number | null;
  priceFresh: boolean; inventoryFresh: boolean;
}
export type BoardSale = {
  id: string; slot: number; state: string; priceRaw: string | null;
  amountVnd: number | null; observedAt: number; source: 'BOARD_UART';
}
export type BoardDevice = {
  id: string; source: 'BOARD_UART'; status: string; gatewayOnline: boolean; lastSeen: number | null;
  board: null | {
    model: string; appVersion: string; uart: string; listening: boolean; conflict: boolean;
    identity: null | { firmware: string; boardId: string; slotCount: number };
    unitVnd: number; lastRxAt: number | null; deviceTime: number;
    balance: null | { raw: string; observedAt: number; fresh: boolean };
  };
  slots: BoardSlot[]; transactions: BoardSale[];
  totals: null | { observedTransactions: number; sold: number; revenueVnd: number; unconverted: number; review: number };
}
export function fresh(at: number | null | undefined, now: number, ttl = 60000) {
  return at != null && now >= at && now - at < ttl;
}
export function boardLive(device: BoardDevice | undefined, now: number, error = '') {
  return !!device && !error && device.status === 'LIVE' && fresh(device.lastSeen, now) && fresh(device.board?.lastRxAt, now);
}
export function toVnd(raw: string | null, unit: number): number | null {
  if (raw == null || !/^[0-9]{1,9}(\.[0-9]{1,2})?$/.test(raw) || !Number.isInteger(unit) || unit <= 0) return null;
  const [whole, fraction = ''] = raw.split('.');
  const value = (BigInt(whole) * 100n + BigInt(fraction.padEnd(2, '0'))) * BigInt(unit);
  if (value % 100n !== 0n || value / 100n > BigInt(Number.MAX_SAFE_INTEGER)) return null;
  return Number(value / 100n);
}
