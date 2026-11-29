/**
 * SPDX-License-Identifier: EPL-2.0
 */
package com.humanfactor.emf.partitioning.examples.extlib;

import org.eclipse.emf.common.util.EList;

/**
 * <!-- begin-user-doc -->
 * A representation of the model object '<em><b>Borrower</b></em>'.
 * <!-- end-user-doc -->
 *
 * <p>
 * The following features are supported:
 * </p>
 * <ul>
 *   <li>{@link com.humanfactor.emf.partitioning.examples.extlib.Borrower#getLoans <em>Loans</em>}</li>
 * </ul>
 *
 * @see com.humanfactor.emf.partitioning.examples.extlib.ExtlibPackage#getBorrower()
 * @model
 * @generated
 */
public interface Borrower extends Person {
	/**
	 * Returns the value of the '<em><b>Loans</b></em>' reference list.
	 * The list contents are of type {@link com.humanfactor.emf.partitioning.examples.extlib.Loan}.
	 * It is bidirectional and its opposite is '{@link com.humanfactor.emf.partitioning.examples.extlib.Loan#getBorrower <em>Borrower</em>}'.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the value of the '<em>Loans</em>' reference list.
	 * @see com.humanfactor.emf.partitioning.examples.extlib.ExtlibPackage#getBorrower_Loans()
	 * @see com.humanfactor.emf.partitioning.examples.extlib.Loan#getBorrower
	 * @model opposite="borrower"
	 * @generated
	 */
	EList<Loan> getLoans();

} // Borrower
