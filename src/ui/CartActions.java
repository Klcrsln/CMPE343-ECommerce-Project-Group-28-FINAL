package ui;

import model.CartItem;
import model.Product;
import model.User;
import service.CartService;
import service.ProductService;
import util.I18n;
import util.UndoManager;

/**
 * Cart changes used by several pages; each one can be undone.
 */
public final class CartActions {

    private static final CartService SERVICE = new CartService();

    private CartActions() {
    }

    /** Adds a product to the cart of the current user; clothing in size M, or the page opens if M is sold out. */
    public static void add(Product product, int quantity) throws Exception {
        if (product.hasSizes() && new ProductService().listStock(product.getProductId()).get("M") <= 0) {
            ProductCard.open(product);
            UndoManager.showInfoToast(I18n.t("cart.choosesize"));
            return;
        }
        add(product, quantity, product.hasSizes() ? "M" : "");
    }

    /** Adds a product with an optional clothing size to the cart of the current user. */
    public static void add(Product product, int quantity, String size) throws Exception {
        User user = Navigator.getCurrentUser();
        if (!user.canShop()) {
            UndoManager.showInfoToast(I18n.t("guest.signin"));
            return;
        }
        if (user.getUserId() == product.getSellerId()) {
            UndoManager.showInfoToast(I18n.t("err.ownproduct"));
            return;
        }
        int before = quantityOf(user, product.getProductId(), size);
        SERVICE.addToCart(user.getUserId(), product.getProductId(), quantity, size);
        String label = size != null && !size.isBlank() ? product.getName() + " (" + size + ")" : product.getName();
        UndoManager.record(user, "CART_ADD", I18n.t("done.cart.add", label),
                () -> undo(user, product.getProductId(), size, before + quantity, before));
    }

    /** Changes the quantity of a cart line; zero removes it. */
    public static void change(CartItem item, int quantity) throws Exception {
        User user = Navigator.getCurrentUser();
        int before = item.getQuantity();
        set(user, item.getProductId(), item.getSelectedSize(), quantity);
        UndoManager.record(user, "CART_UPDATE",
                I18n.t(quantity == 0 ? "done.cart.remove" : "done.cart.change", item.getProductName()),
                () -> undo(user, item.getProductId(), item.getSelectedSize(), quantity, before));
    }

    /** Undoes a change only if the cart still has the quantity from that change. */
    private static void undo(User user, int productId, String size, int changed, int before) throws Exception {
        int now = quantityOf(user, productId, size);
        if (now != changed) throw new IllegalStateException(I18n.t(now == 0 ? "undo.toolate" : "undo.newer"));
        set(user, productId, size, before);
    }

    private static void set(User user, int productId, String size, int quantity) throws Exception {
        if (quantityOf(user, productId, size) == 0) {
            if (quantity > 0) SERVICE.addToCart(user.getUserId(), productId, quantity, size);
        } else {
            SERVICE.updateItemQuantity(user.getUserId(), productId, size, quantity);
        }
    }

    private static int quantityOf(User user, int productId, String size) throws Exception {
        return SERVICE.getCartItems(user.getUserId()).stream()
                .filter(i -> i.getProductId() == productId && i.getSelectedSize().equals(size == null ? "" : size)).mapToInt(CartItem::getQuantity).sum();
    }
}
