package vn.tcn.cash.local;

/** One sellable slot: name, price (VND), stock and an optional local image file. */
public final class Product {
    public final int slot;
    public final String name;
    public final long price;
    public final int stock;
    public final boolean enabled;
    public final String imagePath;

    public Product(int slot, String name, long price, int stock, boolean enabled, String imagePath) {
        this.slot = slot;
        this.name = name;
        this.price = price;
        this.stock = stock;
        this.enabled = enabled;
        this.imagePath = imagePath;
    }

    public boolean sellable() {
        return enabled && stock > 0 && price > 0;
    }
}
