package shop;

import jakarta.persistence.*;

@Entity
public class Article {
    @Id private String sku;
    private int stock;
    protected Article() {}
    public Article(String sku, int stock) { this.sku = sku; this.stock = stock; }
    public int getStock() { return stock; }
    public void setStock(int b) { stock = b; }
}
