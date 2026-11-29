/**
 * SPDX-License-Identifier: EPL-2.0
 */
package com.humanfactor.emf.partitioning.examples.extlib;

import org.eclipse.emf.common.util.EList;

import org.eclipse.emf.ecore.EObject;

/**
 * <!-- begin-user-doc -->
 * A representation of the model object '<em><b>Library</b></em>'.
 * <!-- end-user-doc -->
 *
 * <p>
 * The following features are supported:
 * </p>
 * <ul>
 *   <li>{@link com.humanfactor.emf.partitioning.examples.extlib.Library#getName <em>Name</em>}</li>
 *   <li>{@link com.humanfactor.emf.partitioning.examples.extlib.Library#getBranches <em>Branches</em>}</li>
 *   <li>{@link com.humanfactor.emf.partitioning.examples.extlib.Library#getParentBranch <em>Parent Branch</em>}</li>
 *   <li>{@link com.humanfactor.emf.partitioning.examples.extlib.Library#getWriters <em>Writers</em>}</li>
 *   <li>{@link com.humanfactor.emf.partitioning.examples.extlib.Library#getBooks <em>Books</em>}</li>
 *   <li>{@link com.humanfactor.emf.partitioning.examples.extlib.Library#getEmployees <em>Employees</em>}</li>
 *   <li>{@link com.humanfactor.emf.partitioning.examples.extlib.Library#getBorrowers <em>Borrowers</em>}</li>
 *   <li>{@link com.humanfactor.emf.partitioning.examples.extlib.Library#getLoans <em>Loans</em>}</li>
 * </ul>
 *
 * @see com.humanfactor.emf.partitioning.examples.extlib.ExtlibPackage#getLibrary()
 * @model
 * @generated
 */
public interface Library extends EObject {
	/**
	 * Returns the value of the '<em><b>Name</b></em>' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the value of the '<em>Name</em>' attribute.
	 * @see #setName(String)
	 * @see com.humanfactor.emf.partitioning.examples.extlib.ExtlibPackage#getLibrary_Name()
	 * @model
	 * @generated
	 */
	String getName();

	/**
	 * Sets the value of the '{@link com.humanfactor.emf.partitioning.examples.extlib.Library#getName <em>Name</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @param value the new value of the '<em>Name</em>' attribute.
	 * @see #getName()
	 * @generated
	 */
	void setName(String value);

	/**
	 * Returns the value of the '<em><b>Branches</b></em>' containment reference list.
	 * The list contents are of type {@link com.humanfactor.emf.partitioning.examples.extlib.Library}.
	 * It is bidirectional and its opposite is '{@link com.humanfactor.emf.partitioning.examples.extlib.Library#getParentBranch <em>Parent Branch</em>}'.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the value of the '<em>Branches</em>' containment reference list.
	 * @see com.humanfactor.emf.partitioning.examples.extlib.ExtlibPackage#getLibrary_Branches()
	 * @see com.humanfactor.emf.partitioning.examples.extlib.Library#getParentBranch
	 * @model opposite="parentBranch" containment="true" resolveProxies="true"
	 * @generated
	 */
	EList<Library> getBranches();

	/**
	 * Returns the value of the '<em><b>Parent Branch</b></em>' container reference.
	 * It is bidirectional and its opposite is '{@link com.humanfactor.emf.partitioning.examples.extlib.Library#getBranches <em>Branches</em>}'.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the value of the '<em>Parent Branch</em>' container reference.
	 * @see #setParentBranch(Library)
	 * @see com.humanfactor.emf.partitioning.examples.extlib.ExtlibPackage#getLibrary_ParentBranch()
	 * @see com.humanfactor.emf.partitioning.examples.extlib.Library#getBranches
	 * @model opposite="branches" transient="false"
	 * @generated
	 */
	Library getParentBranch();

	/**
	 * Sets the value of the '{@link com.humanfactor.emf.partitioning.examples.extlib.Library#getParentBranch <em>Parent Branch</em>}' container reference.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @param value the new value of the '<em>Parent Branch</em>' container reference.
	 * @see #getParentBranch()
	 * @generated
	 */
	void setParentBranch(Library value);

	/**
	 * Returns the value of the '<em><b>Writers</b></em>' containment reference list.
	 * The list contents are of type {@link com.humanfactor.emf.partitioning.examples.extlib.Writer}.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the value of the '<em>Writers</em>' containment reference list.
	 * @see com.humanfactor.emf.partitioning.examples.extlib.ExtlibPackage#getLibrary_Writers()
	 * @model containment="true" resolveProxies="true"
	 * @generated
	 */
	EList<Writer> getWriters();

	/**
	 * Returns the value of the '<em><b>Books</b></em>' containment reference list.
	 * The list contents are of type {@link com.humanfactor.emf.partitioning.examples.extlib.Book}.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the value of the '<em>Books</em>' containment reference list.
	 * @see com.humanfactor.emf.partitioning.examples.extlib.ExtlibPackage#getLibrary_Books()
	 * @model containment="true" resolveProxies="true"
	 * @generated
	 */
	EList<Book> getBooks();

	/**
	 * Returns the value of the '<em><b>Employees</b></em>' containment reference list.
	 * The list contents are of type {@link com.humanfactor.emf.partitioning.examples.extlib.Employee}.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the value of the '<em>Employees</em>' containment reference list.
	 * @see com.humanfactor.emf.partitioning.examples.extlib.ExtlibPackage#getLibrary_Employees()
	 * @model containment="true" resolveProxies="true"
	 * @generated
	 */
	EList<Employee> getEmployees();

	/**
	 * Returns the value of the '<em><b>Borrowers</b></em>' containment reference list.
	 * The list contents are of type {@link com.humanfactor.emf.partitioning.examples.extlib.Borrower}.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the value of the '<em>Borrowers</em>' containment reference list.
	 * @see com.humanfactor.emf.partitioning.examples.extlib.ExtlibPackage#getLibrary_Borrowers()
	 * @model containment="true" resolveProxies="true"
	 * @generated
	 */
	EList<Borrower> getBorrowers();

	/**
	 * Returns the value of the '<em><b>Loans</b></em>' containment reference list.
	 * The list contents are of type {@link com.humanfactor.emf.partitioning.examples.extlib.Loan}.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the value of the '<em>Loans</em>' containment reference list.
	 * @see com.humanfactor.emf.partitioning.examples.extlib.ExtlibPackage#getLibrary_Loans()
	 * @model containment="true" resolveProxies="true"
	 * @generated
	 */
	EList<Loan> getLoans();

} // Library
