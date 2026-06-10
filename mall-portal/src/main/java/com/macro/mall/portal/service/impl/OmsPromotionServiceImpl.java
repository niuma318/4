package com.macro.mall.portal.service.impl;

import com.macro.mall.model.OmsCartItem;
import com.macro.mall.model.PmsProductFullReduction;
import com.macro.mall.model.PmsProductLadder;
import com.macro.mall.model.PmsSkuStock;
import com.macro.mall.portal.dao.PortalProductDao;
import com.macro.mall.portal.domain.CartPromotionItem;
import com.macro.mall.portal.domain.PromotionProduct;
import com.macro.mall.portal.service.OmsPromotionService;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * 购物车促销计算。
 * Created by macro on 2018/8/27.
 */
@Service
public class OmsPromotionServiceImpl implements OmsPromotionService {

    private static final BigDecimal ZERO = BigDecimal.ZERO;
    private static final BigDecimal TEN = BigDecimal.TEN;

    @Autowired
    private PortalProductDao portalProductDao;

    @Override
    public List<CartPromotionItem> calcCartPromotion(List<OmsCartItem> cartItemList) {
        Map<Long, List<OmsCartItem>> productCartMap = groupCartItemBySpu(cartItemList);
        List<PromotionProduct> promotionProductList = getPromotionProductList(cartItemList);
        List<CartPromotionItem> cartPromotionItemList = new ArrayList<>();
        for (Map.Entry<Long, List<OmsCartItem>> entry : productCartMap.entrySet()) {
            PromotionProduct promotionProduct = getPromotionProductById(entry.getKey(), promotionProductList);
            List<OmsCartItem> itemList = entry.getValue();
            Integer promotionType = promotionProduct == null ? null : promotionProduct.getPromotionType();
            if (Integer.valueOf(1).equals(promotionType)) {
                handleSinglePromotion(cartPromotionItemList, itemList, promotionProduct);
            } else if (Integer.valueOf(3).equals(promotionType)) {
                handleLadderPromotion(cartPromotionItemList, itemList, promotionProduct);
            } else if (Integer.valueOf(4).equals(promotionType)) {
                handleFullReductionPromotion(cartPromotionItemList, itemList, promotionProduct);
            } else {
                handleNoReduce(cartPromotionItemList, itemList, promotionProduct);
            }
        }
        return cartPromotionItemList;
    }

    private void handleSinglePromotion(List<CartPromotionItem> cartPromotionItemList, List<OmsCartItem> itemList, PromotionProduct promotionProduct) {
        for (OmsCartItem item : itemList) {
            PmsSkuStock skuStock = getOriginalPrice(promotionProduct, item.getProductSkuId());
            BigDecimal originalPrice = getOriginalPrice(item, skuStock);
            BigDecimal promotionPrice = skuStock == null || skuStock.getPromotionPrice() == null ? originalPrice : skuStock.getPromotionPrice();
            CartPromotionItem cartPromotionItem = buildPromotionItem(item, promotionProduct, skuStock, originalPrice);
            cartPromotionItem.setPromotionMessage("单品促销");
            cartPromotionItem.setReduceAmount(originalPrice.subtract(promotionPrice).max(ZERO));
            cartPromotionItemList.add(cartPromotionItem);
        }
    }

    private void handleLadderPromotion(List<CartPromotionItem> cartPromotionItemList, List<OmsCartItem> itemList, PromotionProduct promotionProduct) {
        PmsProductLadder ladder = getProductLadder(getCartItemCount(itemList), promotionProduct.getProductLadderList());
        if (ladder == null || ladder.getDiscount() == null) {
            handleNoReduce(cartPromotionItemList, itemList, promotionProduct);
            return;
        }
        for (OmsCartItem item : itemList) {
            PmsSkuStock skuStock = getOriginalPrice(promotionProduct, item.getProductSkuId());
            BigDecimal originalPrice = getOriginalPrice(item, skuStock);
            CartPromotionItem cartPromotionItem = buildPromotionItem(item, promotionProduct, skuStock, originalPrice);
            cartPromotionItem.setPromotionMessage(getLadderPromotionMessage(ladder));
            cartPromotionItem.setReduceAmount(originalPrice.subtract(ladder.getDiscount().multiply(originalPrice)).max(ZERO));
            cartPromotionItemList.add(cartPromotionItem);
        }
    }

    private void handleFullReductionPromotion(List<CartPromotionItem> cartPromotionItemList, List<OmsCartItem> itemList, PromotionProduct promotionProduct) {
        BigDecimal totalAmount = getCartItemAmount(itemList, promotionProduct);
        PmsProductFullReduction fullReduction = getProductFullReduction(totalAmount, promotionProduct.getProductFullReductionList());
        if (fullReduction == null || ZERO.compareTo(totalAmount) >= 0) {
            handleNoReduce(cartPromotionItemList, itemList, promotionProduct);
            return;
        }
        for (OmsCartItem item : itemList) {
            PmsSkuStock skuStock = getOriginalPrice(promotionProduct, item.getProductSkuId());
            BigDecimal originalPrice = getOriginalPrice(item, skuStock);
            CartPromotionItem cartPromotionItem = buildPromotionItem(item, promotionProduct, skuStock, originalPrice);
            cartPromotionItem.setPromotionMessage(getFullReductionPromotionMessage(fullReduction));
            BigDecimal reduceAmount = originalPrice.divide(totalAmount, 3, RoundingMode.HALF_EVEN).multiply(fullReduction.getReducePrice());
            cartPromotionItem.setReduceAmount(reduceAmount.max(ZERO));
            cartPromotionItemList.add(cartPromotionItem);
        }
    }

    private List<PromotionProduct> getPromotionProductList(List<OmsCartItem> cartItemList) {
        List<Long> productIdList = new ArrayList<>();
        for (OmsCartItem cartItem : cartItemList) {
            productIdList.add(cartItem.getProductId());
        }
        return portalProductDao.getPromotionProductList(productIdList);
    }

    private Map<Long, List<OmsCartItem>> groupCartItemBySpu(List<OmsCartItem> cartItemList) {
        Map<Long, List<OmsCartItem>> productCartMap = new TreeMap<>();
        for (OmsCartItem cartItem : cartItemList) {
            productCartMap.computeIfAbsent(cartItem.getProductId(), key -> new ArrayList<>()).add(cartItem);
        }
        return productCartMap;
    }

    private String getFullReductionPromotionMessage(PmsProductFullReduction fullReduction) {
        StringBuilder sb = new StringBuilder();
        sb.append("满减优惠：");
        sb.append("满");
        sb.append(fullReduction.getFullPrice());
        sb.append("元，");
        sb.append("减");
        sb.append(fullReduction.getReducePrice());
        sb.append("元");
        return sb.toString();
    }

    private void handleNoReduce(List<CartPromotionItem> cartPromotionItemList, List<OmsCartItem> itemList, PromotionProduct promotionProduct) {
        for (OmsCartItem item : itemList) {
            PmsSkuStock skuStock = getOriginalPrice(promotionProduct, item.getProductSkuId());
            CartPromotionItem cartPromotionItem = buildPromotionItem(item, promotionProduct, skuStock, getOriginalPrice(item, skuStock));
            cartPromotionItem.setPromotionMessage("无优惠");
            cartPromotionItem.setReduceAmount(ZERO);
            cartPromotionItemList.add(cartPromotionItem);
        }
    }

    private CartPromotionItem buildPromotionItem(OmsCartItem item, PromotionProduct promotionProduct, PmsSkuStock skuStock, BigDecimal price) {
        CartPromotionItem cartPromotionItem = new CartPromotionItem();
        BeanUtils.copyProperties(item, cartPromotionItem);
        cartPromotionItem.setPrice(price);
        cartPromotionItem.setRealStock(getRealStock(skuStock));
        cartPromotionItem.setIntegration(promotionProduct == null || promotionProduct.getGiftPoint() == null ? 0 : promotionProduct.getGiftPoint());
        cartPromotionItem.setGrowth(promotionProduct == null || promotionProduct.getGiftGrowth() == null ? 0 : promotionProduct.getGiftGrowth());
        return cartPromotionItem;
    }

    private Integer getRealStock(PmsSkuStock skuStock) {
        if (skuStock == null || skuStock.getStock() == null || skuStock.getLockStock() == null) {
            return null;
        }
        return skuStock.getStock() - skuStock.getLockStock();
    }

    private BigDecimal getOriginalPrice(OmsCartItem item, PmsSkuStock skuStock) {
        if (skuStock != null && skuStock.getPrice() != null) {
            return skuStock.getPrice();
        }
        return item.getPrice() == null ? ZERO : item.getPrice();
    }

    private PmsProductFullReduction getProductFullReduction(BigDecimal totalAmount, List<PmsProductFullReduction> fullReductionList) {
        if (CollectionUtils.isEmpty(fullReductionList)) {
            return null;
        }
        fullReductionList.sort(Comparator.comparing(PmsProductFullReduction::getFullPrice).reversed());
        for (PmsProductFullReduction fullReduction : fullReductionList) {
            if (totalAmount.compareTo(fullReduction.getFullPrice()) >= 0) {
                return fullReduction;
            }
        }
        return null;
    }

    private String getLadderPromotionMessage(PmsProductLadder ladder) {
        StringBuilder sb = new StringBuilder();
        sb.append("打折优惠：");
        sb.append("满");
        sb.append(ladder.getCount());
        sb.append("件，");
        sb.append("打");
        sb.append(ladder.getDiscount().multiply(TEN));
        sb.append("折");
        return sb.toString();
    }

    private PmsProductLadder getProductLadder(int count, List<PmsProductLadder> productLadderList) {
        if (CollectionUtils.isEmpty(productLadderList)) {
            return null;
        }
        productLadderList.sort(Comparator.comparing(PmsProductLadder::getCount).reversed());
        for (PmsProductLadder productLadder : productLadderList) {
            if (count >= productLadder.getCount()) {
                return productLadder;
            }
        }
        return null;
    }

    private int getCartItemCount(List<OmsCartItem> itemList) {
        int count = 0;
        for (OmsCartItem item : itemList) {
            count += item.getQuantity() == null ? 0 : item.getQuantity();
        }
        return count;
    }

    private BigDecimal getCartItemAmount(List<OmsCartItem> itemList, PromotionProduct promotionProduct) {
        BigDecimal amount = ZERO;
        for (OmsCartItem item : itemList) {
            PmsSkuStock skuStock = getOriginalPrice(promotionProduct, item.getProductSkuId());
            amount = amount.add(getOriginalPrice(item, skuStock).multiply(BigDecimal.valueOf(item.getQuantity() == null ? 0 : item.getQuantity())));
        }
        return amount;
    }

    private PmsSkuStock getOriginalPrice(PromotionProduct promotionProduct, Long productSkuId) {
        if (promotionProduct == null || CollectionUtils.isEmpty(promotionProduct.getSkuStockList()) || productSkuId == null) {
            return null;
        }
        for (PmsSkuStock skuStock : promotionProduct.getSkuStockList()) {
            if (productSkuId.equals(skuStock.getId())) {
                return skuStock;
            }
        }
        return null;
    }

    private PromotionProduct getPromotionProductById(Long productId, List<PromotionProduct> promotionProductList) {
        if (CollectionUtils.isEmpty(promotionProductList)) {
            return null;
        }
        for (PromotionProduct promotionProduct : promotionProductList) {
            if (productId.equals(promotionProduct.getId())) {
                return promotionProduct;
            }
        }
        return null;
    }
}
