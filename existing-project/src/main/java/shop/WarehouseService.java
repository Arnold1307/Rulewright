package shop;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Existing class. Only change: "implements WarehouseContract". */
@Service
@Transactional
public class WarehouseService implements WarehouseContract {
    private final ArticleRepository articles;
    public WarehouseService(ArticleRepository articles) { this.articles = articles; }

    public int stock(String sku) { return articles.findById(sku).orElseThrow().getStock(); }

    public int withdraw(String sku, int quantity) {
        Article a = articles.findById(sku).orElseThrow();
        a.setStock(a.getStock() - quantity);
        return a.getStock();
    }
}
