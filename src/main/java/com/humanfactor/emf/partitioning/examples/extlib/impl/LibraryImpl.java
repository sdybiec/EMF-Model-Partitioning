/**
 * SPDX-License-Identifier: EPL-2.0
 */
package com.humanfactor.emf.partitioning.examples.extlib.impl;

import com.humanfactor.emf.partitioning.examples.extlib.Book;
import com.humanfactor.emf.partitioning.examples.extlib.Borrower;
import com.humanfactor.emf.partitioning.examples.extlib.Employee;
import com.humanfactor.emf.partitioning.examples.extlib.ExtlibPackage;
import com.humanfactor.emf.partitioning.examples.extlib.Library;
import com.humanfactor.emf.partitioning.examples.extlib.Loan;
import com.humanfactor.emf.partitioning.examples.extlib.Writer;

import java.util.Collection;

import org.eclipse.emf.common.notify.Notification;
import org.eclipse.emf.common.notify.NotificationChain;

import org.eclipse.emf.common.util.EList;

import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.InternalEObject;

import org.eclipse.emf.ecore.impl.ENotificationImpl;
import org.eclipse.emf.ecore.impl.EObjectImpl;

import org.eclipse.emf.ecore.util.EObjectContainmentEList;
import org.eclipse.emf.ecore.util.EObjectContainmentWithInverseEList;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.eclipse.emf.ecore.util.InternalEList;

/**
 * <!-- begin-user-doc -->
 * An implementation of the model object '<em><b>Library</b></em>'.
 * <!-- end-user-doc -->
 * <p>
 * The following features are implemented:
 * </p>
 * <ul>
 *   <li>{@link com.humanfactor.emf.partitioning.examples.extlib.impl.LibraryImpl#getName <em>Name</em>}</li>
 *   <li>{@link com.humanfactor.emf.partitioning.examples.extlib.impl.LibraryImpl#getBranches <em>Branches</em>}</li>
 *   <li>{@link com.humanfactor.emf.partitioning.examples.extlib.impl.LibraryImpl#getParentBranch <em>Parent Branch</em>}</li>
 *   <li>{@link com.humanfactor.emf.partitioning.examples.extlib.impl.LibraryImpl#getWriters <em>Writers</em>}</li>
 *   <li>{@link com.humanfactor.emf.partitioning.examples.extlib.impl.LibraryImpl#getBooks <em>Books</em>}</li>
 *   <li>{@link com.humanfactor.emf.partitioning.examples.extlib.impl.LibraryImpl#getEmployees <em>Employees</em>}</li>
 *   <li>{@link com.humanfactor.emf.partitioning.examples.extlib.impl.LibraryImpl#getBorrowers <em>Borrowers</em>}</li>
 *   <li>{@link com.humanfactor.emf.partitioning.examples.extlib.impl.LibraryImpl#getLoans <em>Loans</em>}</li>
 * </ul>
 *
 * @generated
 */
public class LibraryImpl extends EObjectImpl implements Library {
	/**
	 * The default value of the '{@link #getName() <em>Name</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see #getName()
	 * @generated
	 * @ordered
	 */
	protected static final String NAME_EDEFAULT = null;

	/**
	 * The cached value of the '{@link #getName() <em>Name</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see #getName()
	 * @generated
	 * @ordered
	 */
	protected String name = NAME_EDEFAULT;

	/**
	 * The cached value of the '{@link #getBranches() <em>Branches</em>}' containment reference list.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see #getBranches()
	 * @generated
	 * @ordered
	 */
	protected EList<Library> branches;

	/**
	 * The cached value of the '{@link #getWriters() <em>Writers</em>}' containment reference list.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see #getWriters()
	 * @generated
	 * @ordered
	 */
	protected EList<Writer> writers;

	/**
	 * The cached value of the '{@link #getBooks() <em>Books</em>}' containment reference list.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see #getBooks()
	 * @generated
	 * @ordered
	 */
	protected EList<Book> books;

	/**
	 * The cached value of the '{@link #getEmployees() <em>Employees</em>}' containment reference list.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see #getEmployees()
	 * @generated
	 * @ordered
	 */
	protected EList<Employee> employees;

	/**
	 * The cached value of the '{@link #getBorrowers() <em>Borrowers</em>}' containment reference list.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see #getBorrowers()
	 * @generated
	 * @ordered
	 */
	protected EList<Borrower> borrowers;

	/**
	 * The cached value of the '{@link #getLoans() <em>Loans</em>}' containment reference list.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see #getLoans()
	 * @generated
	 * @ordered
	 */
	protected EList<Loan> loans;

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	protected LibraryImpl() {
		super();
	}

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	@Override
	protected EClass eStaticClass() {
		return ExtlibPackage.Literals.LIBRARY;
	}

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	@Override
	public String getName() {
		return name;
	}

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	@Override
	public void setName(String newName) {
		String oldName = name;
		name = newName;
		if (eNotificationRequired())
			eNotify(new ENotificationImpl(this, Notification.SET, ExtlibPackage.LIBRARY__NAME, oldName, name));
	}

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	@Override
	public EList<Library> getBranches() {
		if (branches == null) {
			branches = new EObjectContainmentWithInverseEList.Resolving<Library>(Library.class, this, ExtlibPackage.LIBRARY__BRANCHES, ExtlibPackage.LIBRARY__PARENT_BRANCH);
		}
		return branches;
	}

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	@Override
	public Library getParentBranch() {
		if (eContainerFeatureID() != ExtlibPackage.LIBRARY__PARENT_BRANCH) return null;
		return (Library)eContainer();
	}

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	public Library basicGetParentBranch() {
		if (eContainerFeatureID() != ExtlibPackage.LIBRARY__PARENT_BRANCH) return null;
		return (Library)eInternalContainer();
	}

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	public NotificationChain basicSetParentBranch(Library newParentBranch, NotificationChain msgs) {
		msgs = eBasicSetContainer((InternalEObject)newParentBranch, ExtlibPackage.LIBRARY__PARENT_BRANCH, msgs);
		return msgs;
	}

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	@Override
	public void setParentBranch(Library newParentBranch) {
		if (newParentBranch != eInternalContainer() || (eContainerFeatureID() != ExtlibPackage.LIBRARY__PARENT_BRANCH && newParentBranch != null)) {
			if (EcoreUtil.isAncestor(this, newParentBranch))
				throw new IllegalArgumentException("Recursive containment not allowed for " + toString());
			NotificationChain msgs = null;
			if (eInternalContainer() != null)
				msgs = eBasicRemoveFromContainer(msgs);
			if (newParentBranch != null)
				msgs = ((InternalEObject)newParentBranch).eInverseAdd(this, ExtlibPackage.LIBRARY__BRANCHES, Library.class, msgs);
			msgs = basicSetParentBranch(newParentBranch, msgs);
			if (msgs != null) msgs.dispatch();
		}
		else if (eNotificationRequired())
			eNotify(new ENotificationImpl(this, Notification.SET, ExtlibPackage.LIBRARY__PARENT_BRANCH, newParentBranch, newParentBranch));
	}

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	@Override
	public EList<Writer> getWriters() {
		if (writers == null) {
			writers = new EObjectContainmentEList.Resolving<Writer>(Writer.class, this, ExtlibPackage.LIBRARY__WRITERS);
		}
		return writers;
	}

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	@Override
	public EList<Book> getBooks() {
		if (books == null) {
			books = new EObjectContainmentEList.Resolving<Book>(Book.class, this, ExtlibPackage.LIBRARY__BOOKS);
		}
		return books;
	}

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	@Override
	public EList<Employee> getEmployees() {
		if (employees == null) {
			employees = new EObjectContainmentEList.Resolving<Employee>(Employee.class, this, ExtlibPackage.LIBRARY__EMPLOYEES);
		}
		return employees;
	}

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	@Override
	public EList<Borrower> getBorrowers() {
		if (borrowers == null) {
			borrowers = new EObjectContainmentEList.Resolving<Borrower>(Borrower.class, this, ExtlibPackage.LIBRARY__BORROWERS);
		}
		return borrowers;
	}

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	@Override
	public EList<Loan> getLoans() {
		if (loans == null) {
			loans = new EObjectContainmentEList.Resolving<Loan>(Loan.class, this, ExtlibPackage.LIBRARY__LOANS);
		}
		return loans;
	}

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	@SuppressWarnings("unchecked")
	@Override
	public NotificationChain eInverseAdd(InternalEObject otherEnd, int featureID, NotificationChain msgs) {
		switch (featureID) {
			case ExtlibPackage.LIBRARY__BRANCHES:
				return ((InternalEList<InternalEObject>)(InternalEList<?>)getBranches()).basicAdd(otherEnd, msgs);
			case ExtlibPackage.LIBRARY__PARENT_BRANCH:
				if (eInternalContainer() != null)
					msgs = eBasicRemoveFromContainer(msgs);
				return basicSetParentBranch((Library)otherEnd, msgs);
		}
		return super.eInverseAdd(otherEnd, featureID, msgs);
	}

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	@Override
	public NotificationChain eInverseRemove(InternalEObject otherEnd, int featureID, NotificationChain msgs) {
		switch (featureID) {
			case ExtlibPackage.LIBRARY__BRANCHES:
				return ((InternalEList<?>)getBranches()).basicRemove(otherEnd, msgs);
			case ExtlibPackage.LIBRARY__PARENT_BRANCH:
				return basicSetParentBranch(null, msgs);
			case ExtlibPackage.LIBRARY__WRITERS:
				return ((InternalEList<?>)getWriters()).basicRemove(otherEnd, msgs);
			case ExtlibPackage.LIBRARY__BOOKS:
				return ((InternalEList<?>)getBooks()).basicRemove(otherEnd, msgs);
			case ExtlibPackage.LIBRARY__EMPLOYEES:
				return ((InternalEList<?>)getEmployees()).basicRemove(otherEnd, msgs);
			case ExtlibPackage.LIBRARY__BORROWERS:
				return ((InternalEList<?>)getBorrowers()).basicRemove(otherEnd, msgs);
			case ExtlibPackage.LIBRARY__LOANS:
				return ((InternalEList<?>)getLoans()).basicRemove(otherEnd, msgs);
		}
		return super.eInverseRemove(otherEnd, featureID, msgs);
	}

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	@Override
	public NotificationChain eBasicRemoveFromContainerFeature(NotificationChain msgs) {
		switch (eContainerFeatureID()) {
			case ExtlibPackage.LIBRARY__PARENT_BRANCH:
				return eInternalContainer().eInverseRemove(this, ExtlibPackage.LIBRARY__BRANCHES, Library.class, msgs);
		}
		return super.eBasicRemoveFromContainerFeature(msgs);
	}

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	@Override
	public Object eGet(int featureID, boolean resolve, boolean coreType) {
		switch (featureID) {
			case ExtlibPackage.LIBRARY__NAME:
				return getName();
			case ExtlibPackage.LIBRARY__BRANCHES:
				return getBranches();
			case ExtlibPackage.LIBRARY__PARENT_BRANCH:
				if (resolve) return getParentBranch();
				return basicGetParentBranch();
			case ExtlibPackage.LIBRARY__WRITERS:
				return getWriters();
			case ExtlibPackage.LIBRARY__BOOKS:
				return getBooks();
			case ExtlibPackage.LIBRARY__EMPLOYEES:
				return getEmployees();
			case ExtlibPackage.LIBRARY__BORROWERS:
				return getBorrowers();
			case ExtlibPackage.LIBRARY__LOANS:
				return getLoans();
		}
		return super.eGet(featureID, resolve, coreType);
	}

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	@SuppressWarnings("unchecked")
	@Override
	public void eSet(int featureID, Object newValue) {
		switch (featureID) {
			case ExtlibPackage.LIBRARY__NAME:
				setName((String)newValue);
				return;
			case ExtlibPackage.LIBRARY__BRANCHES:
				getBranches().clear();
				getBranches().addAll((Collection<? extends Library>)newValue);
				return;
			case ExtlibPackage.LIBRARY__PARENT_BRANCH:
				setParentBranch((Library)newValue);
				return;
			case ExtlibPackage.LIBRARY__WRITERS:
				getWriters().clear();
				getWriters().addAll((Collection<? extends Writer>)newValue);
				return;
			case ExtlibPackage.LIBRARY__BOOKS:
				getBooks().clear();
				getBooks().addAll((Collection<? extends Book>)newValue);
				return;
			case ExtlibPackage.LIBRARY__EMPLOYEES:
				getEmployees().clear();
				getEmployees().addAll((Collection<? extends Employee>)newValue);
				return;
			case ExtlibPackage.LIBRARY__BORROWERS:
				getBorrowers().clear();
				getBorrowers().addAll((Collection<? extends Borrower>)newValue);
				return;
			case ExtlibPackage.LIBRARY__LOANS:
				getLoans().clear();
				getLoans().addAll((Collection<? extends Loan>)newValue);
				return;
		}
		super.eSet(featureID, newValue);
	}

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	@Override
	public void eUnset(int featureID) {
		switch (featureID) {
			case ExtlibPackage.LIBRARY__NAME:
				setName(NAME_EDEFAULT);
				return;
			case ExtlibPackage.LIBRARY__BRANCHES:
				getBranches().clear();
				return;
			case ExtlibPackage.LIBRARY__PARENT_BRANCH:
				setParentBranch((Library)null);
				return;
			case ExtlibPackage.LIBRARY__WRITERS:
				getWriters().clear();
				return;
			case ExtlibPackage.LIBRARY__BOOKS:
				getBooks().clear();
				return;
			case ExtlibPackage.LIBRARY__EMPLOYEES:
				getEmployees().clear();
				return;
			case ExtlibPackage.LIBRARY__BORROWERS:
				getBorrowers().clear();
				return;
			case ExtlibPackage.LIBRARY__LOANS:
				getLoans().clear();
				return;
		}
		super.eUnset(featureID);
	}

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	@Override
	public boolean eIsSet(int featureID) {
		switch (featureID) {
			case ExtlibPackage.LIBRARY__NAME:
				return NAME_EDEFAULT == null ? name != null : !NAME_EDEFAULT.equals(name);
			case ExtlibPackage.LIBRARY__BRANCHES:
				return branches != null && !branches.isEmpty();
			case ExtlibPackage.LIBRARY__PARENT_BRANCH:
				return basicGetParentBranch() != null;
			case ExtlibPackage.LIBRARY__WRITERS:
				return writers != null && !writers.isEmpty();
			case ExtlibPackage.LIBRARY__BOOKS:
				return books != null && !books.isEmpty();
			case ExtlibPackage.LIBRARY__EMPLOYEES:
				return employees != null && !employees.isEmpty();
			case ExtlibPackage.LIBRARY__BORROWERS:
				return borrowers != null && !borrowers.isEmpty();
			case ExtlibPackage.LIBRARY__LOANS:
				return loans != null && !loans.isEmpty();
		}
		return super.eIsSet(featureID);
	}

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	@Override
	public String toString() {
		if (eIsProxy()) return super.toString();

		StringBuilder result = new StringBuilder(super.toString());
		result.append(" (name: ");
		result.append(name);
		result.append(')');
		return result.toString();
	}

} //LibraryImpl
