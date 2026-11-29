/**
 * SPDX-License-Identifier: EPL-2.0
 */
package com.humanfactor.emf.partitioning.examples.extlib.impl;

import com.humanfactor.emf.partitioning.examples.extlib.Book;
import com.humanfactor.emf.partitioning.examples.extlib.Borrower;
import com.humanfactor.emf.partitioning.examples.extlib.ExtlibPackage;
import com.humanfactor.emf.partitioning.examples.extlib.Loan;

import org.eclipse.emf.common.notify.Notification;
import org.eclipse.emf.common.notify.NotificationChain;

import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.InternalEObject;

import org.eclipse.emf.ecore.impl.ENotificationImpl;
import org.eclipse.emf.ecore.impl.EObjectImpl;

/**
 * <!-- begin-user-doc -->
 * An implementation of the model object '<em><b>Loan</b></em>'.
 * <!-- end-user-doc -->
 * <p>
 * The following features are implemented:
 * </p>
 * <ul>
 *   <li>{@link com.humanfactor.emf.partitioning.examples.extlib.impl.LoanImpl#getCheckoutDate <em>Checkout Date</em>}</li>
 *   <li>{@link com.humanfactor.emf.partitioning.examples.extlib.impl.LoanImpl#getDueDate <em>Due Date</em>}</li>
 *   <li>{@link com.humanfactor.emf.partitioning.examples.extlib.impl.LoanImpl#isReturned <em>Returned</em>}</li>
 *   <li>{@link com.humanfactor.emf.partitioning.examples.extlib.impl.LoanImpl#getItem <em>Item</em>}</li>
 *   <li>{@link com.humanfactor.emf.partitioning.examples.extlib.impl.LoanImpl#getBorrower <em>Borrower</em>}</li>
 * </ul>
 *
 * @generated
 */
public class LoanImpl extends EObjectImpl implements Loan {
	/**
	 * The default value of the '{@link #getCheckoutDate() <em>Checkout Date</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see #getCheckoutDate()
	 * @generated
	 * @ordered
	 */
	protected static final long CHECKOUT_DATE_EDEFAULT = 0L;

	/**
	 * The cached value of the '{@link #getCheckoutDate() <em>Checkout Date</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see #getCheckoutDate()
	 * @generated
	 * @ordered
	 */
	protected long checkoutDate = CHECKOUT_DATE_EDEFAULT;

	/**
	 * The default value of the '{@link #getDueDate() <em>Due Date</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see #getDueDate()
	 * @generated
	 * @ordered
	 */
	protected static final long DUE_DATE_EDEFAULT = 0L;

	/**
	 * The cached value of the '{@link #getDueDate() <em>Due Date</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see #getDueDate()
	 * @generated
	 * @ordered
	 */
	protected long dueDate = DUE_DATE_EDEFAULT;

	/**
	 * The default value of the '{@link #isReturned() <em>Returned</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see #isReturned()
	 * @generated
	 * @ordered
	 */
	protected static final boolean RETURNED_EDEFAULT = false;

	/**
	 * The cached value of the '{@link #isReturned() <em>Returned</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see #isReturned()
	 * @generated
	 * @ordered
	 */
	protected boolean returned = RETURNED_EDEFAULT;

	/**
	 * The cached value of the '{@link #getItem() <em>Item</em>}' reference.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see #getItem()
	 * @generated
	 * @ordered
	 */
	protected Book item;

	/**
	 * The cached value of the '{@link #getBorrower() <em>Borrower</em>}' reference.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see #getBorrower()
	 * @generated
	 * @ordered
	 */
	protected Borrower borrower;

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	protected LoanImpl() {
		super();
	}

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	@Override
	protected EClass eStaticClass() {
		return ExtlibPackage.Literals.LOAN;
	}

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	@Override
	public long getCheckoutDate() {
		return checkoutDate;
	}

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	@Override
	public void setCheckoutDate(long newCheckoutDate) {
		long oldCheckoutDate = checkoutDate;
		checkoutDate = newCheckoutDate;
		if (eNotificationRequired())
			eNotify(new ENotificationImpl(this, Notification.SET, ExtlibPackage.LOAN__CHECKOUT_DATE, oldCheckoutDate, checkoutDate));
	}

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	@Override
	public long getDueDate() {
		return dueDate;
	}

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	@Override
	public void setDueDate(long newDueDate) {
		long oldDueDate = dueDate;
		dueDate = newDueDate;
		if (eNotificationRequired())
			eNotify(new ENotificationImpl(this, Notification.SET, ExtlibPackage.LOAN__DUE_DATE, oldDueDate, dueDate));
	}

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	@Override
	public boolean isReturned() {
		return returned;
	}

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	@Override
	public void setReturned(boolean newReturned) {
		boolean oldReturned = returned;
		returned = newReturned;
		if (eNotificationRequired())
			eNotify(new ENotificationImpl(this, Notification.SET, ExtlibPackage.LOAN__RETURNED, oldReturned, returned));
	}

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	@Override
	public Book getItem() {
		if (item != null && item.eIsProxy()) {
			InternalEObject oldItem = (InternalEObject)item;
			item = (Book)eResolveProxy(oldItem);
			if (item != oldItem) {
				if (eNotificationRequired())
					eNotify(new ENotificationImpl(this, Notification.RESOLVE, ExtlibPackage.LOAN__ITEM, oldItem, item));
			}
		}
		return item;
	}

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	public Book basicGetItem() {
		return item;
	}

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	@Override
	public void setItem(Book newItem) {
		Book oldItem = item;
		item = newItem;
		if (eNotificationRequired())
			eNotify(new ENotificationImpl(this, Notification.SET, ExtlibPackage.LOAN__ITEM, oldItem, item));
	}

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	@Override
	public Borrower getBorrower() {
		if (borrower != null && borrower.eIsProxy()) {
			InternalEObject oldBorrower = (InternalEObject)borrower;
			borrower = (Borrower)eResolveProxy(oldBorrower);
			if (borrower != oldBorrower) {
				if (eNotificationRequired())
					eNotify(new ENotificationImpl(this, Notification.RESOLVE, ExtlibPackage.LOAN__BORROWER, oldBorrower, borrower));
			}
		}
		return borrower;
	}

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	public Borrower basicGetBorrower() {
		return borrower;
	}

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	public NotificationChain basicSetBorrower(Borrower newBorrower, NotificationChain msgs) {
		Borrower oldBorrower = borrower;
		borrower = newBorrower;
		if (eNotificationRequired()) {
			ENotificationImpl notification = new ENotificationImpl(this, Notification.SET, ExtlibPackage.LOAN__BORROWER, oldBorrower, newBorrower);
			if (msgs == null) msgs = notification; else msgs.add(notification);
		}
		return msgs;
	}

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	@Override
	public void setBorrower(Borrower newBorrower) {
		if (newBorrower != borrower) {
			NotificationChain msgs = null;
			if (borrower != null)
				msgs = ((InternalEObject)borrower).eInverseRemove(this, ExtlibPackage.BORROWER__LOANS, Borrower.class, msgs);
			if (newBorrower != null)
				msgs = ((InternalEObject)newBorrower).eInverseAdd(this, ExtlibPackage.BORROWER__LOANS, Borrower.class, msgs);
			msgs = basicSetBorrower(newBorrower, msgs);
			if (msgs != null) msgs.dispatch();
		}
		else if (eNotificationRequired())
			eNotify(new ENotificationImpl(this, Notification.SET, ExtlibPackage.LOAN__BORROWER, newBorrower, newBorrower));
	}

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	@Override
	public NotificationChain eInverseAdd(InternalEObject otherEnd, int featureID, NotificationChain msgs) {
		switch (featureID) {
			case ExtlibPackage.LOAN__BORROWER:
				if (borrower != null)
					msgs = ((InternalEObject)borrower).eInverseRemove(this, ExtlibPackage.BORROWER__LOANS, Borrower.class, msgs);
				return basicSetBorrower((Borrower)otherEnd, msgs);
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
			case ExtlibPackage.LOAN__BORROWER:
				return basicSetBorrower(null, msgs);
		}
		return super.eInverseRemove(otherEnd, featureID, msgs);
	}

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	@Override
	public Object eGet(int featureID, boolean resolve, boolean coreType) {
		switch (featureID) {
			case ExtlibPackage.LOAN__CHECKOUT_DATE:
				return getCheckoutDate();
			case ExtlibPackage.LOAN__DUE_DATE:
				return getDueDate();
			case ExtlibPackage.LOAN__RETURNED:
				return isReturned();
			case ExtlibPackage.LOAN__ITEM:
				if (resolve) return getItem();
				return basicGetItem();
			case ExtlibPackage.LOAN__BORROWER:
				if (resolve) return getBorrower();
				return basicGetBorrower();
		}
		return super.eGet(featureID, resolve, coreType);
	}

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	@Override
	public void eSet(int featureID, Object newValue) {
		switch (featureID) {
			case ExtlibPackage.LOAN__CHECKOUT_DATE:
				setCheckoutDate((Long)newValue);
				return;
			case ExtlibPackage.LOAN__DUE_DATE:
				setDueDate((Long)newValue);
				return;
			case ExtlibPackage.LOAN__RETURNED:
				setReturned((Boolean)newValue);
				return;
			case ExtlibPackage.LOAN__ITEM:
				setItem((Book)newValue);
				return;
			case ExtlibPackage.LOAN__BORROWER:
				setBorrower((Borrower)newValue);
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
			case ExtlibPackage.LOAN__CHECKOUT_DATE:
				setCheckoutDate(CHECKOUT_DATE_EDEFAULT);
				return;
			case ExtlibPackage.LOAN__DUE_DATE:
				setDueDate(DUE_DATE_EDEFAULT);
				return;
			case ExtlibPackage.LOAN__RETURNED:
				setReturned(RETURNED_EDEFAULT);
				return;
			case ExtlibPackage.LOAN__ITEM:
				setItem((Book)null);
				return;
			case ExtlibPackage.LOAN__BORROWER:
				setBorrower((Borrower)null);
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
			case ExtlibPackage.LOAN__CHECKOUT_DATE:
				return checkoutDate != CHECKOUT_DATE_EDEFAULT;
			case ExtlibPackage.LOAN__DUE_DATE:
				return dueDate != DUE_DATE_EDEFAULT;
			case ExtlibPackage.LOAN__RETURNED:
				return returned != RETURNED_EDEFAULT;
			case ExtlibPackage.LOAN__ITEM:
				return item != null;
			case ExtlibPackage.LOAN__BORROWER:
				return borrower != null;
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
		result.append(" (checkoutDate: ");
		result.append(checkoutDate);
		result.append(", dueDate: ");
		result.append(dueDate);
		result.append(", returned: ");
		result.append(returned);
		result.append(')');
		return result.toString();
	}

} //LoanImpl
