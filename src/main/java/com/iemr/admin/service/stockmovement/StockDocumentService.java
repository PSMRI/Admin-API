/*
* AMRIT – Accessible Medical Records via Integrated Technology 
* Integrated EHR (Electronic Health Records) Solution 
*
* Copyright (C) "Piramal Swasthya Management and Research Institute" 
*
* This file is part of AMRIT.
*
* This program is free software: you can redistribute it and/or modify
* it under the terms of the GNU General Public License as published by
* the Free Software Foundation, either version 3 of the License, or
* (at your option) any later version.
*
* This program is distributed in the hope that it will be useful,
* but WITHOUT ANY WARRANTY; without even the implied warranty of
* MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
* GNU General Public License for more details.
*
* You should have received a copy of the GNU General Public License
* along with this program.  If not, see https://www.gnu.org/licenses/.
*/
package com.iemr.admin.service.stockmovement;

import static com.iemr.admin.service.stockmovement.StockSupport.toInt;

import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

/** Uploaded documents of the Stock Movement API (receipt Excel / PDF, local purchase invoice copy). */
@Service
public class StockDocumentService {

	public static final String RECEIPT_UPLOAD = "RECEIPT_UPLOAD";
	public static final String LP_INVOICE = "LP_INVOICE";

	@PersistenceContext
	private EntityManager em;

	private final StockSupport support;

	public StockDocumentService(StockSupport support) {
		this.support = support;
	}

	/** Stored file. */
	public static class StoredDocument {
		public Integer documentId;
		public String docType;
		public Integer facilityId;
		public Integer refId;
		public String fileName;
		public String contentType;
		public byte[] content;
	}

	/** Checks size and extension, stores the file and returns its documentID. Must run in a transaction. */
	public Integer store(StockContext ctx, String docType, Integer refId, MultipartFile file, long maxBytes,
			Set<String> allowedExtensions) {
		if (file == null || file.isEmpty()) {
			throw StockException.invalid("file is mandatory");
		}
		if (file.getSize() > maxBytes) {
			throw StockException.invalid("File is larger than " + (maxBytes / (1024 * 1024)) + " MB");
		}
		String ext = extension(file.getOriginalFilename());
		if (!allowedExtensions.contains(ext)) {
			throw StockException.invalid("File type ." + ext + " is not allowed. Allowed: " + allowedExtensions);
		}
		byte[] bytes;
		try {
			bytes = file.getBytes();
		} catch (IOException e) {
			throw StockException.invalid("The file could not be read");
		}
		em.createNativeQuery("INSERT INTO t_stock_document (DocType, FacilityID, RefID, FileName, ContentType, "
				+ "FileSize, Content, CreatedBy) VALUES (:t, :f, :r, :n, :c, :s, :b, :u)").setParameter("t", docType)
				.setParameter("f", ctx.storeId).setParameter("r", refId)
				.setParameter("n", file.getOriginalFilename() == null ? "upload." + ext : file.getOriginalFilename())
				.setParameter("c", file.getContentType()).setParameter("s", file.getSize()).setParameter("b", bytes)
				.setParameter("u", ctx.userName).executeUpdate();
		Integer id = support.lastInsertId();
		support.audit(ctx, "STOCK_DOCUMENT", id, "UPLOAD", null, docType);
		return id;
	}

	/** Document with content, or null. */
	public StoredDocument load(Integer documentId) {
		@SuppressWarnings("unchecked")
		List<Object[]> rows = em.createNativeQuery("SELECT d.DocumentID, d.DocType, d.FacilityID, d.RefID, d.FileName, "
				+ "d.ContentType, d.Content FROM t_stock_document d WHERE d.DocumentID = :id")
				.setParameter("id", documentId).getResultList();
		if (rows.isEmpty()) {
			return null;
		}
		Object[] r = rows.get(0);
		StoredDocument d = new StoredDocument();
		d.documentId = toInt(r[0]);
		d.docType = (String) r[1];
		d.facilityId = toInt(r[2]);
		d.refId = toInt(r[3]);
		d.fileName = (String) r[4];
		d.contentType = (String) r[5];
		d.content = (byte[]) r[6];
		return d;
	}

	public void linkToRef(Integer documentId, Integer refId) {
		em.createNativeQuery("UPDATE t_stock_document SET RefID = :r WHERE DocumentID = :id").setParameter("r", refId)
				.setParameter("id", documentId).executeUpdate();
	}

	/** The caller may download: own store's document, or a local purchase invoice they approve. */
	public StoredDocument loadForDownload(StockContext ctx, Integer documentId) {
		StoredDocument d = load(documentId);
		if (d == null) {
			throw StockException.invalid("Document " + documentId + " was not found");
		}
		if (ctx.globalViewer || (ctx.hasStore() && ctx.storeId.equals(d.facilityId)) || support.canSeeStore(ctx, d.facilityId)) {
			return d;
		}
		if (LP_INVOICE.equals(d.docType) && d.refId != null && ctx.hasStore()) {
			Number n = (Number) em.createNativeQuery("SELECT COUNT(*) FROM t_local_purchase lp WHERE "
					+ "lp.LocalPurchaseID = :id AND lp.ApproverFacilityID = :f").setParameter("id", d.refId)
					.setParameter("f", ctx.storeId).getSingleResult();
			if (n.intValue() > 0) {
				return d;
			}
		}
		throw StockException.forbidden("This document belongs to another store");
	}

	public static String extension(String fileName) {
		if (fileName == null || fileName.lastIndexOf('.') < 0) {
			return "";
		}
		return fileName.substring(fileName.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
	}
}
