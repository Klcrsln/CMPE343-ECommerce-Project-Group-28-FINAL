package controller;

import dao.OrderDAO;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.Timeline;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.util.Duration;
import model.Order;
import model.OrderStatus;
import model.User;
import service.CheckoutService;
import ui.Navigator;
import ui.Page;
import ui.Ui;
import util.I18n;
import util.Motion;
import util.PdfInvoiceGenerator;
import util.UndoManager;

import java.io.File;
import java.util.stream.Collectors;

/**
 * Purchase history with seller-approval, shipping, carrier delivery status, delivery notes, cancellation, and PDF invoices.
 */
public class OrdersController implements Page {

    @FXML private ScrollPane scroll;
    @FXML private VBox list;

    private final OrderDAO orderDAO = new OrderDAO();
    private final CheckoutService checkoutService = new CheckoutService();
    private final User user = Navigator.getCurrentUser();

    @Override
    public void refresh() throws Exception {
        list.getChildren().clear();
        for (Order order : orderDAO.listOrdersByUser(user.getUserId())) list.getChildren().add(row(order));
        if (list.getChildren().isEmpty()) list.getChildren().add(Ui.emptyState("orders", I18n.t("orders.empty")));
        Motion.revealOnScroll(scroll, list.getChildren());
    }

    private Node row(Order order) {
        HBox head = new HBox(12, Ui.label(I18n.t("orders.number", order.getOrderId()), "h2"),
                Ui.label(Ui.date(order.getCreatedAt()), "muted"), Ui.spacer(),
                Ui.label(I18n.t("payment." + order.getPaymentMethod()), "muted"),
                Ui.label(Ui.money(order.getTotalAmount()), "price-big"));
        head.setAlignment(Pos.BASELINE_LEFT);

        String products = order.getItems().stream()
                .map(i -> i.getQuantity() + " × " + i.getDisplayName()).collect(Collectors.joining(",  "));
        Label carrier = Ui.label(order.getCarrierName() == null ? I18n.t("orders.waiting")
                : I18n.t("orders.carrier", order.getCarrierName()), "muted");
        HBox foot = new HBox(8, carrier, Ui.spacer());
        VBox row = new VBox(12, head, Ui.label(products));

        if (order.getCancelledAt() != null) {
            String msg = order.getStatus() == OrderStatus.DELIVERED
                    ? I18n.t("order.returned", Ui.date(order.getCancelledAt()))
                    : I18n.t("order.cancelled", Ui.date(order.getCancelledAt()));
            if (order.getDeliveryNote() != null && !order.getDeliveryNote().isBlank()) {
                msg += " · " + order.getDeliveryNote();
            }
            row.getChildren().add(Ui.label(msg, "warning"));
        } else if (order.getStatus() == OrderStatus.REJECTED) {
            String msg = I18n.t("order.rejected");
            if (order.getDeliveryNote() != null && !order.getDeliveryNote().isBlank()) {
                msg += " · " + order.getDeliveryNote();
            }
            row.getChildren().add(Ui.label(msg, "note"));
        } else {
            if (order.isChangeable()) {
                foot.getChildren().add(Ui.button(I18n.t("order.cancel"), "ghost", () -> cancel(order)));
            }
            if (order.canEditAddress()) {
                foot.getChildren().add(Ui.button(I18n.t("order.address"), "ghost", () -> editAddress(order, row)));
            }
            if (order.getStatus() == OrderStatus.DELIVERED) {
                foot.getChildren().add(Ui.button(I18n.t("order.return"), "ghost", () -> requestReturn(order)));
            }
            foot.getChildren().add(Ui.button(I18n.t("orders.pdf"), "secondary", () -> savePdf(order)));
            foot.setAlignment(Pos.CENTER_LEFT);
            row.getChildren().add(Ui.label(I18n.t("order.addressline", order.getDeliveryAddress()), "muted"));
            if (order.getStatus() == OrderStatus.UNDELIVERED) {
                String noteText = order.getDeliveryNote() != null && !order.getDeliveryNote().isBlank()
                        ? I18n.t("order.undelivered.note", order.getDeliveryNote())
                        : I18n.t("status.UNDELIVERED");
                row.getChildren().add(Ui.label(noteText, "note"));
            } else {
                row.getChildren().add(progress(order.getStatus()));
            }
            row.getChildren().add(foot);
        }
        row.getStyleClass().add("row");
        return row;
    }

    private Node progress(OrderStatus status) {
        ProgressBar bar = new ProgressBar(0);
        bar.setMaxWidth(Double.MAX_VALUE);
        HBox steps = new HBox();
        int activeIdx = Math.max(0, OrderStatus.PROGRESS_STEPS.indexOf(status));
        for (OrderStatus step : OrderStatus.PROGRESS_STEPS) {
            Label name = Ui.label(I18n.t("status." + step), step == status ? "strong" : "muted");
            name.setMaxWidth(Double.MAX_VALUE);
            name.setPrefWidth(100);
            name.setAlignment(Pos.CENTER_RIGHT);
            HBox.setHgrow(name, Priority.ALWAYS);
            steps.getChildren().add(name);
        }
        double value = (activeIdx + 1) / (double) OrderStatus.PROGRESS_STEPS.size();
        Timeline fill = new Timeline(new KeyFrame(Duration.millis(900),
                new KeyValue(bar.progressProperty(), value, Motion.EASE)));
        fill.setDelay(Duration.millis(250));
        fill.play();
        return new VBox(6, bar, steps);
    }

    private void cancel(Order order) throws Exception {
        Integer giftCoupon = checkoutService.cancelOrder(order);
        refresh();
        UndoManager.record(user, "ORDER_CANCEL", I18n.t("done.cancel", order.getOrderId()),
                () -> checkoutService.undoCancel(order, giftCoupon));
    }

    /** Lets the customer return a delivered order with a reason and automatic refund. */
    private void requestReturn(Order order) {
        Dialog<String> dialog = new Dialog<>();
        dialog.initOwner(list.getScene().getWindow());
        dialog.setTitle(I18n.t("order.return"));
        dialog.setHeaderText(I18n.t("orders.number", order.getOrderId()));
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);

        ComboBox<String> reasons = new ComboBox<>();
        reasons.setMaxWidth(Double.MAX_VALUE);
        reasons.getItems().addAll(
                I18n.t("return.reason.size"),
                I18n.t("return.reason.damaged"),
                I18n.t("return.reason.different"),
                I18n.t("return.reason.wrong")
        );
        reasons.getSelectionModel().selectFirst();
        TextField note = new TextField();
        note.setPromptText(I18n.t("delivery.note.custom"));

        VBox box = new VBox(10, new Label(I18n.t("return.choose")), reasons, note);
        box.setPrefWidth(360);
        dialog.getDialogPane().setContent(box);
        Ui.styleDialog(dialog, list);

        dialog.setResultConverter(btn -> {
            if (btn != ButtonType.OK) return null;
            String custom = note.getText().trim();
            return custom.isEmpty() ? reasons.getValue() : reasons.getValue() + " — " + custom;
        });
        dialog.showAndWait().ifPresent(reason -> Ui.attempt(() -> {
            Integer giftCoupon = checkoutService.returnDeliveredOrder(order, reason);
            refresh();
            UndoManager.record(user, "ORDER_RETURN", I18n.t("done.return", order.getOrderId()),
                    () -> checkoutService.undoReturnDelivered(order, giftCoupon));
        }));
    }

    /** Replaces the last line of an order with an address field. */
    private void editAddress(Order order, VBox row) {
        String old = order.getDeliveryAddress();
        TextField field = new TextField(old.replaceAll("\\s+", " "));
        HBox.setHgrow(field, Priority.ALWAYS);
        HBox form = new HBox(8, field, Ui.button(I18n.t("btn.save"), "primary", () -> {
            String address = field.getText().trim();
            if (address.equals(old)) {
                refresh();
                return;
            }
            checkoutService.changeAddress(order, old, address);
            refresh();
            UndoManager.record(user, "ORDER_ADDRESS", I18n.t("done.address", order.getOrderId()),
                    () -> checkoutService.undoChangeAddress(order, address));
        }), Ui.button(I18n.t("btn.close"), "ghost", this::refresh));
        row.getChildren().set(row.getChildren().size() - 1, form);
        Motion.enter(form, 0);
        field.requestFocus();
    }

    private void savePdf(Order order) throws Exception {
        FileChooser chooser = new FileChooser();
        chooser.setInitialFileName("HepsiTrend_Fatura_" + order.getOrderId() + ".pdf");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("PDF", "*.pdf"));
        File file = chooser.showSaveDialog(list.getScene().getWindow());
        if (file == null) return;
        PdfInvoiceGenerator.exportPdf(order, user.getFullName(), file);
        UndoManager.showInfoToast(I18n.t("done.pdf", file.getName()));
    }
}
