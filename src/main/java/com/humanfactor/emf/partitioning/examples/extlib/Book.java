/**
 * SPDX-License-Identifier: EPL-2.0
 */
package com.humanfactor.emf.partitioning.examples.extlib;

import org.eclipse.emf.ecore.EObject;

/**
 * <!-- begin-user-doc -->
 * A representation of the model object '<em><b>Book</b></em>'.
 * <!-- end-user-doc -->
 *
 * <p>
 * The following features are supported:
 * </p>
 * <ul>
 *   <li>{@link com.humanfactor.emf.partitioning.examples.extlib.Book#getTitle <em>Title</em>}</li>
 *   <li>{@link com.humanfactor.emf.partitioning.examples.extlib.Book#getPages <em>Pages</em>}</li>
 *   <li>{@link com.humanfactor.emf.partitioning.examples.extlib.Book#getCopies <em>Copies</em>}</li>
 *   <li>{@link com.humanfactor.emf.partitioning.examples.extlib.Book#getCategory <em>Category</em>}</li>
 *   <li>{@link com.humanfactor.emf.partitioning.examples.extlib.Book#getAuthor <em>Author</em>}</li>
 * </ul>
 *
 * @see com.humanfactor.emf.partitioning.examples.extlib.ExtlibPackage#getBook()
 * @model
 * @generated
 */
public interface Book extends EObject {
	/**
	 * Returns the value of the '<em><b>Title</b></em>' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the value of the '<em>Title</em>' attribute.
	 * @see #setTitle(String)
	 * @see com.humanfactor.emf.partitioning.examples.extlib.ExtlibPackage#getBook_Title()
	 * @model
	 * @generated
	 */
	String getTitle();

	/**
	 * Sets the value of the '{@link com.humanfactor.emf.partitioning.examples.extlib.Book#getTitle <em>Title</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @param value the new value of the '<em>Title</em>' attribute.
	 * @see #getTitle()
	 * @generated
	 */
	void setTitle(String value);

	/**
	 * Returns the value of the '<em><b>Pages</b></em>' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the value of the '<em>Pages</em>' attribute.
	 * @see #setPages(int)
	 * @see com.humanfactor.emf.partitioning.examples.extlib.ExtlibPackage#getBook_Pages()
	 * @model
	 * @generated
	 */
	int getPages();

	/**
	 * Sets the value of the '{@link com.humanfactor.emf.partitioning.examples.extlib.Book#getPages <em>Pages</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @param value the new value of the '<em>Pages</em>' attribute.
	 * @see #getPages()
	 * @generated
	 */
	void setPages(int value);

	/**
	 * Returns the value of the '<em><b>Copies</b></em>' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the value of the '<em>Copies</em>' attribute.
	 * @see #setCopies(int)
	 * @see com.humanfactor.emf.partitioning.examples.extlib.ExtlibPackage#getBook_Copies()
	 * @model
	 * @generated
	 */
	int getCopies();

	/**
	 * Sets the value of the '{@link com.humanfactor.emf.partitioning.examples.extlib.Book#getCopies <em>Copies</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @param value the new value of the '<em>Copies</em>' attribute.
	 * @see #getCopies()
	 * @generated
	 */
	void setCopies(int value);

	/**
	 * Returns the value of the '<em><b>Category</b></em>' attribute.
	 * The literals are from the enumeration {@link com.humanfactor.emf.partitioning.examples.extlib.BookCategory}.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the value of the '<em>Category</em>' attribute.
	 * @see com.humanfactor.emf.partitioning.examples.extlib.BookCategory
	 * @see #setCategory(BookCategory)
	 * @see com.humanfactor.emf.partitioning.examples.extlib.ExtlibPackage#getBook_Category()
	 * @model
	 * @generated
	 */
	BookCategory getCategory();

	/**
	 * Sets the value of the '{@link com.humanfactor.emf.partitioning.examples.extlib.Book#getCategory <em>Category</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @param value the new value of the '<em>Category</em>' attribute.
	 * @see com.humanfactor.emf.partitioning.examples.extlib.BookCategory
	 * @see #getCategory()
	 * @generated
	 */
	void setCategory(BookCategory value);

	/**
	 * Returns the value of the '<em><b>Author</b></em>' reference.
	 * It is bidirectional and its opposite is '{@link com.humanfactor.emf.partitioning.examples.extlib.Writer#getBooks <em>Books</em>}'.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the value of the '<em>Author</em>' reference.
	 * @see #setAuthor(Writer)
	 * @see com.humanfactor.emf.partitioning.examples.extlib.ExtlibPackage#getBook_Author()
	 * @see com.humanfactor.emf.partitioning.examples.extlib.Writer#getBooks
	 * @model opposite="books" required="true"
	 * @generated
	 */
	Writer getAuthor();

	/**
	 * Sets the value of the '{@link com.humanfactor.emf.partitioning.examples.extlib.Book#getAuthor <em>Author</em>}' reference.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @param value the new value of the '<em>Author</em>' reference.
	 * @see #getAuthor()
	 * @generated
	 */
	void setAuthor(Writer value);

} // Book
