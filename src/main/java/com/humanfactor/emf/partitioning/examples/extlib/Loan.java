/**
 * SPDX-License-Identifier: EPL-2.0
 */
package com.humanfactor.emf.partitioning.examples.extlib;

import org.eclipse.emf.ecore.EObject;

/**
 * <!-- begin-user-doc -->
 * A representation of the model object '<em><b>Loan</b></em>'.
 * <!-- end-user-doc -->
 *
 * <p>
 * The following features are supported:
 * </p>
 * <ul>
 *   <li>{@link com.humanfactor.emf.partitioning.examples.extlib.Loan#getCheckoutDate <em>Checkout Date</em>}</li>
 *   <li>{@link com.humanfactor.emf.partitioning.examples.extlib.Loan#getDueDate <em>Due Date</em>}</li>
 *   <li>{@link com.humanfactor.emf.partitioning.examples.extlib.Loan#isReturned <em>Returned</em>}</li>
 *   <li>{@link com.humanfactor.emf.partitioning.examples.extlib.Loan#getItem <em>Item</em>}</li>
 *   <li>{@link com.humanfactor.emf.partitioning.examples.extlib.Loan#getBorrower <em>Borrower</em>}</li>
 * </ul>
 *
 * @see com.humanfactor.emf.partitioning.examples.extlib.ExtlibPackage#getLoan()
 * @model
 * @generated
 */
public interface Loan extends EObject {
	/**
	 * Returns the value of the '<em><b>Checkout Date</b></em>' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the value of the '<em>Checkout Date</em>' attribute.
	 * @see #setCheckoutDate(long)
	 * @see com.humanfactor.emf.partitioning.examples.extlib.ExtlibPackage#getLoan_CheckoutDate()
	 * @model
	 * @generated
	 */
	long getCheckoutDate();

	/**
	 * Sets the value of the '{@link com.humanfactor.emf.partitioning.examples.extlib.Loan#getCheckoutDate <em>Checkout Date</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @param value the new value of the '<em>Checkout Date</em>' attribute.
	 * @see #getCheckoutDate()
	 * @generated
	 */
	void setCheckoutDate(long value);

	/**
	 * Returns the value of the '<em><b>Due Date</b></em>' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the value of the '<em>Due Date</em>' attribute.
	 * @see #setDueDate(long)
	 * @see com.humanfactor.emf.partitioning.examples.extlib.ExtlibPackage#getLoan_DueDate()
	 * @model
	 * @generated
	 */
	long getDueDate();

	/**
	 * Sets the value of the '{@link com.humanfactor.emf.partitioning.examples.extlib.Loan#getDueDate <em>Due Date</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @param value the new value of the '<em>Due Date</em>' attribute.
	 * @see #getDueDate()
	 * @generated
	 */
	void setDueDate(long value);

	/**
	 * Returns the value of the '<em><b>Returned</b></em>' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the value of the '<em>Returned</em>' attribute.
	 * @see #setReturned(boolean)
	 * @see com.humanfactor.emf.partitioning.examples.extlib.ExtlibPackage#getLoan_Returned()
	 * @model
	 * @generated
	 */
	boolean isReturned();

	/**
	 * Sets the value of the '{@link com.humanfactor.emf.partitioning.examples.extlib.Loan#isReturned <em>Returned</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @param value the new value of the '<em>Returned</em>' attribute.
	 * @see #isReturned()
	 * @generated
	 */
	void setReturned(boolean value);

	/**
	 * Returns the value of the '<em><b>Item</b></em>' reference.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the value of the '<em>Item</em>' reference.
	 * @see #setItem(Book)
	 * @see com.humanfactor.emf.partitioning.examples.extlib.ExtlibPackage#getLoan_Item()
	 * @model required="true"
	 * @generated
	 */
	Book getItem();

	/**
	 * Sets the value of the '{@link com.humanfactor.emf.partitioning.examples.extlib.Loan#getItem <em>Item</em>}' reference.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @param value the new value of the '<em>Item</em>' reference.
	 * @see #getItem()
	 * @generated
	 */
	void setItem(Book value);

	/**
	 * Returns the value of the '<em><b>Borrower</b></em>' reference.
	 * It is bidirectional and its opposite is '{@link com.humanfactor.emf.partitioning.examples.extlib.Borrower#getLoans <em>Loans</em>}'.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the value of the '<em>Borrower</em>' reference.
	 * @see #setBorrower(Borrower)
	 * @see com.humanfactor.emf.partitioning.examples.extlib.ExtlibPackage#getLoan_Borrower()
	 * @see com.humanfactor.emf.partitioning.examples.extlib.Borrower#getLoans
	 * @model opposite="loans" required="true"
	 * @generated
	 */
	Borrower getBorrower();

	/**
	 * Sets the value of the '{@link com.humanfactor.emf.partitioning.examples.extlib.Loan#getBorrower <em>Borrower</em>}' reference.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @param value the new value of the '<em>Borrower</em>' reference.
	 * @see #getBorrower()
	 * @generated
	 */
	void setBorrower(Borrower value);

} // Loan
