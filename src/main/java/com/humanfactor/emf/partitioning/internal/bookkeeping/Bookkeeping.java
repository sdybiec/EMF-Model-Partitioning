/**
 * SPDX-License-Identifier: EPL-2.0
 */
package com.humanfactor.emf.partitioning.internal.bookkeeping;

import java.util.Collection;

import org.eclipse.emf.common.notify.Notification;
import org.eclipse.emf.common.notify.NotificationChain;

import org.eclipse.emf.common.util.EList;

import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.InternalEObject;

import org.eclipse.emf.ecore.impl.ENotificationImpl;
import org.eclipse.emf.ecore.impl.MinimalEObjectImpl;

import org.eclipse.emf.ecore.util.EObjectContainmentEList;
import org.eclipse.emf.ecore.util.EObjectResolvingEList;
import org.eclipse.emf.ecore.util.InternalEList;

/**
 * <!-- begin-user-doc -->
 * A representation of the model object '<em><b>Bookkeeping</b></em>'.
 * <!-- end-user-doc -->
 *
 * <p>
 * The following features are supported:
 * </p>
 * <ul>
 *   <li>{@link com.humanfactor.emf.partitioning.internal.bookkeeping.Bookkeeping#getRecords <em>Records</em>}</li>
 *   <li>{@link com.humanfactor.emf.partitioning.internal.bookkeeping.Bookkeeping#getRegistered <em>Registered</em>}</li>
 *   <li>{@link com.humanfactor.emf.partitioning.internal.bookkeeping.Bookkeeping#getHeldForOperation <em>Held For Operation</em>}</li>
 *   <li>{@link com.humanfactor.emf.partitioning.internal.bookkeeping.Bookkeeping#getOperations <em>Operations</em>}</li>
 *   <li>{@link com.humanfactor.emf.partitioning.internal.bookkeeping.Bookkeeping#getSuspensions <em>Suspensions</em>}</li>
 * </ul>
 *
 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.BookkeepingPackage#getBookkeeping()
 * @model kind="class"
 * @generated
 */
public class Bookkeeping extends MinimalEObjectImpl.Container implements EObject {
	/**
	 * The cached value of the '{@link #getRecords() <em>Records</em>}' containment reference list.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see #getRecords()
	 * @generated
	 * @ordered
	 */
	protected EList<PartitionRecord> records;

	/**
	 * The cached value of the '{@link #getRegistered() <em>Registered</em>}' reference list.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see #getRegistered()
	 * @generated
	 * @ordered
	 */
	protected EList<PartitionRecord> registered;

	/**
	 * The cached value of the '{@link #getHeldForOperation() <em>Held For Operation</em>}' reference list.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see #getHeldForOperation()
	 * @generated
	 * @ordered
	 */
	protected EList<PartitionRecord> heldForOperation;

	/**
	 * The default value of the '{@link #getOperations() <em>Operations</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see #getOperations()
	 * @generated
	 * @ordered
	 */
	protected static final int OPERATIONS_EDEFAULT = 0;

	/**
	 * The cached value of the '{@link #getOperations() <em>Operations</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see #getOperations()
	 * @generated
	 * @ordered
	 */
	protected int operations = OPERATIONS_EDEFAULT;

	/**
	 * The default value of the '{@link #getSuspensions() <em>Suspensions</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see #getSuspensions()
	 * @generated
	 * @ordered
	 */
	protected static final int SUSPENSIONS_EDEFAULT = 0;

	/**
	 * The cached value of the '{@link #getSuspensions() <em>Suspensions</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see #getSuspensions()
	 * @generated
	 * @ordered
	 */
	protected int suspensions = SUSPENSIONS_EDEFAULT;

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	protected Bookkeeping() {
		super();
	}

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	@Override
	protected EClass eStaticClass() {
		return BookkeepingPackage.Literals.BOOKKEEPING;
	}

	/**
	 * Returns the value of the '<em><b>Records</b></em>' containment reference list.
	 * The list contents are of type {@link com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionRecord}.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the value of the '<em>Records</em>' containment reference list.
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.BookkeepingPackage#getBookkeeping_Records()
	 * @model containment="true"
	 * @generated
	 */
	public EList<PartitionRecord> getRecords() {
		if (records == null) {
			records = new EObjectContainmentEList<PartitionRecord>(PartitionRecord.class, this, BookkeepingPackage.BOOKKEEPING__RECORDS);
		}
		return records;
	}

	/**
	 * Returns the value of the '<em><b>Registered</b></em>' reference list.
	 * The list contents are of type {@link com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionRecord}.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the value of the '<em>Registered</em>' reference list.
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.BookkeepingPackage#getBookkeeping_Registered()
	 * @model
	 * @generated
	 */
	public EList<PartitionRecord> getRegistered() {
		if (registered == null) {
			registered = new EObjectResolvingEList<PartitionRecord>(PartitionRecord.class, this, BookkeepingPackage.BOOKKEEPING__REGISTERED);
		}
		return registered;
	}

	/**
	 * Returns the value of the '<em><b>Held For Operation</b></em>' reference list.
	 * The list contents are of type {@link com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionRecord}.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the value of the '<em>Held For Operation</em>' reference list.
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.BookkeepingPackage#getBookkeeping_HeldForOperation()
	 * @model
	 * @generated
	 */
	public EList<PartitionRecord> getHeldForOperation() {
		if (heldForOperation == null) {
			heldForOperation = new EObjectResolvingEList<PartitionRecord>(PartitionRecord.class, this, BookkeepingPackage.BOOKKEEPING__HELD_FOR_OPERATION);
		}
		return heldForOperation;
	}

	/**
	 * Returns the value of the '<em><b>Operations</b></em>' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the value of the '<em>Operations</em>' attribute.
	 * @see #setOperations(int)
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.BookkeepingPackage#getBookkeeping_Operations()
	 * @model
	 * @generated
	 */
	public int getOperations() {
		return operations;
	}

	/**
	 * Sets the value of the '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.Bookkeeping#getOperations <em>Operations</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @param newOperations the new value of the '<em>Operations</em>' attribute.
	 * @see #getOperations()
	 * @generated
	 */
	public void setOperations(int newOperations) {
		int oldOperations = operations;
		operations = newOperations;
		if (eNotificationRequired())
			eNotify(new ENotificationImpl(this, Notification.SET, BookkeepingPackage.BOOKKEEPING__OPERATIONS, oldOperations, operations));
	}

	/**
	 * Returns the value of the '<em><b>Suspensions</b></em>' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the value of the '<em>Suspensions</em>' attribute.
	 * @see #setSuspensions(int)
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.BookkeepingPackage#getBookkeeping_Suspensions()
	 * @model
	 * @generated
	 */
	public int getSuspensions() {
		return suspensions;
	}

	/**
	 * Sets the value of the '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.Bookkeeping#getSuspensions <em>Suspensions</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @param newSuspensions the new value of the '<em>Suspensions</em>' attribute.
	 * @see #getSuspensions()
	 * @generated
	 */
	public void setSuspensions(int newSuspensions) {
		int oldSuspensions = suspensions;
		suspensions = newSuspensions;
		if (eNotificationRequired())
			eNotify(new ENotificationImpl(this, Notification.SET, BookkeepingPackage.BOOKKEEPING__SUSPENSIONS, oldSuspensions, suspensions));
	}

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	@Override
	public NotificationChain eInverseRemove(InternalEObject otherEnd, int featureID, NotificationChain msgs) {
		switch (featureID) {
			case BookkeepingPackage.BOOKKEEPING__RECORDS:
				return ((InternalEList<?>)getRecords()).basicRemove(otherEnd, msgs);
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
			case BookkeepingPackage.BOOKKEEPING__RECORDS:
				return getRecords();
			case BookkeepingPackage.BOOKKEEPING__REGISTERED:
				return getRegistered();
			case BookkeepingPackage.BOOKKEEPING__HELD_FOR_OPERATION:
				return getHeldForOperation();
			case BookkeepingPackage.BOOKKEEPING__OPERATIONS:
				return getOperations();
			case BookkeepingPackage.BOOKKEEPING__SUSPENSIONS:
				return getSuspensions();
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
			case BookkeepingPackage.BOOKKEEPING__RECORDS:
				getRecords().clear();
				getRecords().addAll((Collection<? extends PartitionRecord>)newValue);
				return;
			case BookkeepingPackage.BOOKKEEPING__REGISTERED:
				getRegistered().clear();
				getRegistered().addAll((Collection<? extends PartitionRecord>)newValue);
				return;
			case BookkeepingPackage.BOOKKEEPING__HELD_FOR_OPERATION:
				getHeldForOperation().clear();
				getHeldForOperation().addAll((Collection<? extends PartitionRecord>)newValue);
				return;
			case BookkeepingPackage.BOOKKEEPING__OPERATIONS:
				setOperations((Integer)newValue);
				return;
			case BookkeepingPackage.BOOKKEEPING__SUSPENSIONS:
				setSuspensions((Integer)newValue);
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
			case BookkeepingPackage.BOOKKEEPING__RECORDS:
				getRecords().clear();
				return;
			case BookkeepingPackage.BOOKKEEPING__REGISTERED:
				getRegistered().clear();
				return;
			case BookkeepingPackage.BOOKKEEPING__HELD_FOR_OPERATION:
				getHeldForOperation().clear();
				return;
			case BookkeepingPackage.BOOKKEEPING__OPERATIONS:
				setOperations(OPERATIONS_EDEFAULT);
				return;
			case BookkeepingPackage.BOOKKEEPING__SUSPENSIONS:
				setSuspensions(SUSPENSIONS_EDEFAULT);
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
			case BookkeepingPackage.BOOKKEEPING__RECORDS:
				return records != null && !records.isEmpty();
			case BookkeepingPackage.BOOKKEEPING__REGISTERED:
				return registered != null && !registered.isEmpty();
			case BookkeepingPackage.BOOKKEEPING__HELD_FOR_OPERATION:
				return heldForOperation != null && !heldForOperation.isEmpty();
			case BookkeepingPackage.BOOKKEEPING__OPERATIONS:
				return operations != OPERATIONS_EDEFAULT;
			case BookkeepingPackage.BOOKKEEPING__SUSPENSIONS:
				return suspensions != SUSPENSIONS_EDEFAULT;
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
		result.append(" (operations: ");
		result.append(operations);
		result.append(", suspensions: ");
		result.append(suspensions);
		result.append(')');
		return result.toString();
	}

} // Bookkeeping
